package com.bookk.billing.data.datasource

import com.bookk.billing.domain.api.BILLING_SCHEMA
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.database.createDatabase
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import library.encryption.test.MaskingKeyWrapper
import library.encryption.test.UnkeyedBlindIndex
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SubscriptionStorageMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val CALLERS = 8
        private const val LONG_TOKEN_LENGTH = 1000
        private val container = GenericContainer(DockerImageName.parse("mariadb:11.8.3-ubi9"))
            .withEnv("MARIADB_ROOT_PASSWORD", PASSWORD)
            .withExposedPorts(PORT)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2))
        private lateinit var transactionManager: ExposedTransactionManager

        @JvmStatic
        @BeforeAll
        fun startMariaDb() {
            container.start()
            val database = createDatabase(
                schemaName = BILLING_SCHEMA,
                dbUrl = "mariadb://${container.host}",
                dbPort = container.getMappedPort(PORT).toString(),
                dbUsername = "root",
                dbPassword = PASSWORD,
            )
            transactionManager = ExposedTransactionManager(database)
        }
    }

    private class SutFixture {
        val owners = SubscriptionOwnerDataSourceImpl()
        val subscriptions = SubscriptionDataSourceImpl(MaskingKeyWrapper(), UnkeyedBlindIndex())

        suspend fun insertOwner(): Uuid {
            val userId = Uuid.random()
            transactionManager.transaction { owners.getOrCreatePurchaseAccountId(userId) }.getOrThrow()
            return userId
        }
    }

    @Test
    fun `should give simultaneous first requests of one owner the same purchase account id`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()

        whenn()
        val ids = withContext(Dispatchers.IO) {
            List(CALLERS) {
                async { transactionManager.transaction { fixture.owners.getOrCreatePurchaseAccountId(userId) } }
            }.awaitAll()
        }

        then()
        assertEquals(1, ids.map { it.getOrThrow() }.toSet().size)
    }

    @Test
    fun `should store a long purchase token once for simultaneous requests of two accounts`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val owners = List(2) { fixture.insertOwner() }
        val token = "t".repeat(LONG_TOKEN_LENGTH)
        val periodEnd = Instant.parse("2027-02-01T10:00:00Z")

        whenn()
        val results = withContext(Dispatchers.IO) {
            owners.map { owner ->
                val subscription = Subscription.stub(periodEndsAt = periodEnd)
                async {
                    transactionManager.transaction {
                        fixture.subscriptions.create(
                            owner,
                            subscription,
                            SourceSubscriptionId(token),
                            periodEnd,
                            recoverable = false,
                            awaitsAcknowledgement = false,
                        )
                    }
                }
            }.awaitAll()
        }

        then()
        assertEquals(1, results.count { it.isSuccess })
        assertTrue(results.single { it.isFailure }.exceptionOrNull() is Error.UniqueConstraintFailed)
    }

    @Test
    fun `should not replace an entitlement renewed by a transaction still open`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userId = fixture.insertOwner()
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val renewal = Entitlement.stub(until = now + 30.days)
        transactionManager.transactionOrThrow {
            fixture.owners.saveAnnounced(userId, Entitlement.stub(until = now))
        }
        val renewed = CompletableDeferred<Unit>()

        whenn()
        val replaced = withContext(Dispatchers.IO) {
            val purchase = async {
                transactionManager.transactionOrThrow {
                    fixture.owners.getOrCreateForUpdate(userId)
                    fixture.owners.saveAnnounced(userId, renewal)
                    renewed.complete(Unit)
                    delay(300.milliseconds)
                }
            }
            renewed.await()
            val replacement = transactionManager.transactionOrThrow(TransactionIsolation.READ_COMMITTED) {
                fixture.owners.replaceEndedEntitlement(userId, Entitlement.NONE, now)
            }
            purchase.await()
            replacement
        }

        then()
        val owner = transactionManager.transactionOrThrow { fixture.owners.getForUpdate(userId) }
        assertFalse(replaced)
        assertEquals(renewal, owner?.announced)
    }
}
