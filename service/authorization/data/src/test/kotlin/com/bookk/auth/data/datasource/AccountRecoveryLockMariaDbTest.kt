package com.bookk.auth.data.datasource

import com.bookk.auth.data.orm.table.AuthenticationTable
import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.database.createDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.uuid.Uuid

internal class AccountRecoveryLockMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val CONCURRENT_FINISHES = 8
        private val container = GenericContainer(DockerImageName.parse("mariadb:11.8.3-ubi9"))
            .withEnv("MARIADB_ROOT_PASSWORD", PASSWORD)
            .withExposedPorts(PORT)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2))
        private lateinit var database: Database

        @JvmStatic
        @BeforeAll
        fun startMariaDb() {
            container.start()
            database = createDatabase(
                schemaName = "authorization",
                dbUrl = "mariadb://${container.host}",
                dbPort = container.getMappedPort(PORT).toString(),
                dbUsername = "root",
                dbPassword = PASSWORD,
                maxPoolSize = CONCURRENT_FINISHES,
            )
        }
    }

    private class SutFixture {
        val sut = AccountDataSourceImpl()
        val transactionManager = ExposedTransactionManager(database)

        suspend fun accountWithOpenRecovery(): Uuid = suspendTransaction(db = database) {
            val account = sut.createAuthorization(Authentication.stub())
            AuthenticationTable.update(where = { AuthenticationTable.id eq account.id }) {
                it[recoveryAllowedUntil] = Clock.System.now() + 1.days
            }
            account.id
        }

        suspend fun useRecovery(authId: Uuid): Boolean {
            return transactionManager.transaction {
                val account = requireNotNull(sut.getAuthRecordByIdForUpdate(authId))
                val open = account.isRecoveryOpenAt(Clock.System.now())
                if (open) sut.closeRecovery(authId)
                open
            }.getOrThrow()
        }
    }

    @Test
    fun `should let only one of several concurrent finishes use an opened recovery`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val authId = fixture.accountWithOpenRecovery()

        whenn()
        val used = withContext(Dispatchers.IO) {
            List(CONCURRENT_FINISHES) { async { fixture.useRecovery(authId) } }.awaitAll()
        }

        then()
        assertEquals(1, used.count { it }) { used.toString() }
        val account = suspendTransaction(db = database) { fixture.sut.getAuthRecordById(authId) }
        assertNull(requireNotNull(account).recoveryAllowedUntil)
    }
}
