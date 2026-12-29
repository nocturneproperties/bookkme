package com.bookk.appointments.data.datasource

import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.database.createDatabase
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentPermissionOrderMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val EMPLOYEES = 30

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
                schemaName = "appointments",
                dbUrl = "mariadb://${container.host}",
                dbPort = container.getMappedPort(PORT).toString(),
                dbUsername = "root",
                dbPassword = PASSWORD,
                maxPoolSize = 10,
            )
        }
    }

    private class SutFixture {
        val sut = AppointmentPermissionDataSourceImpl()
        val transactionManager = ExposedTransactionManager(database)
        val business = BusinessSnapshot.stub()

        suspend fun attachBusiness() {
            transactionManager.transactionOrThrow { AppointmentSubscriptionDataSourceImpl().attachBusiness(business) }
        }

        suspend fun suspendWhileAnOlderGrantArrives(userId: Uuid): List<Result<Unit>> = withContext(Dispatchers.IO) {
            listOf(
                async { setPermission(userId, suspended = true, updatedAt = Instant.fromEpochSeconds(20)) },
                async { setPermission(userId, suspended = false, updatedAt = Instant.fromEpochSeconds(10)) },
            ).awaitAll()
        }

        private suspend fun setPermission(userId: Uuid, suspended: Boolean, updatedAt: Instant): Result<Unit> {
            return transactionManager.transaction {
                sut.setPermission(userId, business.id, ResourcePermission.FULL, suspended, updatedAt)
            }
        }

        suspend fun permissionOf(userId: Uuid): Result<ResourcePermission> = transactionManager.transaction {
            sut.getPermission(userId, business.id)
        }
    }

    @Test
    fun `should end up suspended when an older grant arrives at the same moment`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.attachBusiness()
        val userIds = List(EMPLOYEES) { Uuid.random() }

        whenn()
        val writes = userIds.flatMap { fixture.suspendWhileAnOlderGrantArrives(it) }

        then()
        writes.forEach { it.getOrThrow() }
        userIds.forEach { assertTrue(fixture.permissionOf(it).exceptionOrNull() is EmployeeAccessSuspended) }
    }
}
