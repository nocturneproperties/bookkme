package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.ClientAppointmentStatsTable
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.ClientAppointmentStats
import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.database.createDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ClientAppointmentStatsMariaDbTest {

    companion object {
        private val SLOWER_THAN_INNODB_TRX_CACHE_REFRESH = 150.milliseconds
        private const val POLLS_BEFORE_GIVING_UP = 10
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val MIGRATION = "/db/migration/appointments/V15__migration_script.sql"

        private val container = GenericContainer(DockerImageName.parse("mariadb:11.8.3-ubi9"))
            .withEnv("MARIADB_ROOT_PASSWORD", PASSWORD)
            .withExposedPorts(PORT)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2))

        private lateinit var database: Database
        private lateinit var waiterDatabase: Database

        @JvmStatic
        @BeforeAll
        fun startMariaDb() {
            container.start()
            database = connect(maxPoolSize = 10)
            waiterDatabase = connect(maxPoolSize = 1)
        }

        private fun connect(maxPoolSize: Int): Database {
            return createDatabase(
                schemaName = "appointments",
                dbUrl = "mariadb://${container.host}",
                dbPort = container.getMappedPort(PORT).toString(),
                dbUsername = "root",
                dbPassword = PASSWORD,
                maxPoolSize = maxPoolSize,
            )
        }
    }

    private class SutFixture {
        val sut = ClientAppointmentStatsDataSourceImpl()
        val appointments = AppointmentDataSourceImpl(testSnapshotCipher())
        val settings = AppointmentSettingsDataSourceImpl()
        val subscriptions = AppointmentSubscriptionDataSourceImpl()

        suspend fun business(): Uuid {
            val snapshot = BusinessSnapshot.stub()
            suspendTransaction(db = database) {
                subscriptions.attachBusiness(snapshot)
                settings.create(AppointmentSettings.stub(snapshot.id))
            }
            return snapshot.id
        }

        suspend fun book(businessId: Uuid, clientId: Uuid): Uuid {
            val request = AppointmentRequest.stub(
                businessId = businessId,
                date = Instant.parse("2030-06-03T10:00:00Z"),
                createdAt = Instant.parse("2030-06-01T09:00:00Z"),
            )
            val booked = request.copy(client = request.client.copy(id = clientId))
            return suspendTransaction(db = database) {
                appointments.create(booked).also { sut.record(AppointmentStatusChange.created(it)) }
            }.id
        }

        suspend fun cancel(id: Uuid) {
            val before = appointments.getForUpdate(id)
            sut.record(AppointmentStatusChange.between(before, appointments.cancel(id, "reason")))
        }

        suspend fun markNoShow(id: Uuid) {
            val before = appointments.getForUpdate(id)
            sut.record(AppointmentStatusChange.between(before, appointments.markNoShow(id)))
        }

        suspend fun erase(businessId: Uuid, clientId: Uuid) {
            appointments.anonymizeClient(businessId, clientId)
            sut.deleteForClient(businessId, clientId)
        }

        suspend fun stats(businessId: Uuid, clientId: Uuid): ClientAppointmentStats {
            return suspendTransaction(db = database) { sut.get(businessId, clientId) }
        }

        suspend fun noShowWhileCancelling(cancelledId: Uuid, noShowId: Uuid): ConcurrentNoShow {
            val cancelled = CompletableDeferred<Unit>()
            val releaseCancel = CompletableDeferred<Unit>()
            val transactionManager = ExposedTransactionManager(waiterDatabase)
            var attempts = 0
            return withContext(Dispatchers.IO) {
                val cancel = async {
                    suspendTransaction(db = database) {
                        cancel(cancelledId)
                        cancelled.complete(Unit)
                        releaseCancel.await()
                    }
                }
                cancelled.await()
                val noShow = async {
                    transactionManager.transaction {
                        attempts++
                        markNoShow(noShowId)
                    }
                }
                val waited = waitedForLock { noShow.isCompleted }
                releaseCancel.complete(Unit)
                cancel.await()
                ConcurrentNoShow(waited = waited, result = noShow.await(), attempts = attempts)
            }
        }

        suspend fun backfill(businessId: Uuid) {
            val backfill = checkNotNull(javaClass.getResource(MIGRATION)).readText().lines()
                .single { it.startsWith("INSERT IGNORE INTO client_appointment_stats") }
            suspendTransaction(db = database) {
                ClientAppointmentStatsTable.deleteWhere { ClientAppointmentStatsTable.businessId eq businessId }
                exec(backfill)
                exec(backfill)
            }
        }

        private suspend fun waitedForLock(finished: () -> Boolean): Boolean {
            repeat(POLLS_BEFORE_GIVING_UP) {
                if (finished()) return false
                if (transactionsWaitingForLock() > 0) {
                    delay(SLOWER_THAN_INNODB_TRX_CACHE_REFRESH)
                    return !finished()
                }
                delay(SLOWER_THAN_INNODB_TRX_CACHE_REFRESH)
            }
            return false
        }

        private suspend fun transactionsWaitingForLock(): Long = suspendTransaction(db = database) {
            exec("SELECT COUNT(*) FROM information_schema.INNODB_TRX WHERE trx_state = 'LOCK WAIT'") { rows ->
                rows.next()
                rows.getLong(1)
            } ?: 0L
        }
    }

    private class ConcurrentNoShow(val waited: Boolean, val result: Result<*>, val attempts: Int)

    @Test
    fun `should keep both changes when two appointments of a client change at once`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        val cancelledId = fixture.book(businessId, clientId)
        val noShowId = fixture.book(businessId, clientId)

        whenn()
        val noShow = fixture.noShowWhileCancelling(cancelledId, noShowId)

        then()
        assertTrue(noShow.waited)
        assertTrue(noShow.result.isSuccess)
        assertEquals(2, noShow.attempts)
        val expected = ClientAppointmentStats(clientId, appointmentCount = 1, noShowCount = 1)
        assertEquals(expected, fixture.stats(businessId, clientId))
    }

    @Test
    fun `should backfill the same counts the appointment writes keep`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        val otherClientId = Uuid.random()
        val cancelledId = fixture.book(businessId, clientId)
        val noShowId = fixture.book(businessId, clientId)
        fixture.book(businessId, clientId)
        val onlyCancelledId = fixture.book(businessId, otherClientId)
        suspendTransaction(db = database) {
            fixture.cancel(cancelledId)
            fixture.markNoShow(noShowId)
            fixture.cancel(onlyCancelledId)
        }
        val kept = fixture.stats(businessId, clientId) to fixture.stats(businessId, otherClientId)

        whenn()
        fixture.backfill(businessId)

        then()
        assertEquals(ClientAppointmentStats(clientId, appointmentCount = 2, noShowCount = 1), kept.first)
        assertEquals(ClientAppointmentStats(otherClientId, appointmentCount = 0, noShowCount = 0), kept.second)
        assertEquals(kept, fixture.stats(businessId, clientId) to fixture.stats(businessId, otherClientId))
    }

    @Test
    fun `should not backfill the counts of erased clients`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val erasedClientId = Uuid.random()
        val keptClientId = Uuid.random()
        fixture.book(businessId, erasedClientId)
        fixture.book(businessId, keptClientId)
        suspendTransaction(db = database) { fixture.erase(businessId, erasedClientId) }

        whenn()
        fixture.backfill(businessId)

        then()
        assertEquals(ClientAppointmentStats.none(erasedClientId), fixture.stats(businessId, erasedClientId))
        assertEquals(1, fixture.stats(businessId, keptClientId).appointmentCount)
    }
}
