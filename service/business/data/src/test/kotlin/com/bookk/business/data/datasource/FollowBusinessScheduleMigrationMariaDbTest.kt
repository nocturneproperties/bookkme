package com.bookk.business.data.datasource

import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.core.data.database.createDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import library.schedule.DayOffRange
import library.schedule.Schedule
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import kotlin.uuid.Uuid

internal class FollowBusinessScheduleMigrationMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val SCRIPT = "db/migration/business/V25__migration_script.sql"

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
                schemaName = "business",
                dbUrl = "mariadb://${container.host}",
                dbPort = container.getMappedPort(PORT).toString(),
                dbUsername = "root",
                dbPassword = PASSWORD,
            )
        }
    }

    @BeforeEach
    fun startFromEmptyTables() {
        transaction(db = database) { exec("DELETE FROM business") }
    }

    private class SutFixture {
        val employees = EmployeeDataSourceImpl(testContactCipher())
        val businesses = BusinessDataSourceImpl()
        val vacation = listOf(DayOffRange(LocalDate(2027, 7, 1), LocalDate(2027, 7, 14)))
        val ownHours = Schedule(
            workingDays = listOf(DayOfWeek.SUNDAY),
            workingHours = mapOf(DayOfWeek.SUNDAY to listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))),
            dayOffs = vacation,
        )

        suspend fun createBusiness(ownerId: Uuid): Uuid = suspendTransaction(db = database) {
            businesses.createBusiness(ownerId, "Salon", "USD", TimeZone.UTC).id
        }

        suspend fun createEmployee(businessId: Uuid, userId: Uuid): Employee = suspendTransaction(db = database) {
            employees.createEmployee(Employee.stub(businessId = businessId, userId = userId, schedule = ownHours))
        }

        suspend fun businessSchedule(businessId: Uuid): Schedule = suspendTransaction(db = database) {
            requireNotNull(businesses.getBusinessById(businessId)).schedule
        }

        suspend fun employee(businessId: Uuid, id: Uuid): Employee = suspendTransaction(db = database) {
            requireNotNull(employees.getEmployee(businessId, id))
        }

        suspend fun runMigrationAgain() {
            val statements = requireNotNull(javaClass.classLoader.getResource(SCRIPT)).readText()
                .split(";\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            suspendTransaction(db = database) { statements.forEach { exec(it) } }
        }
    }

    @Test
    fun `should make an owner who is the only employee follow the business hours and keep their days off`() =
        runIntegrationTest {
            given()
            val fixture = SutFixture()
            val ownerId = Uuid.random()
            val businessId = fixture.createBusiness(ownerId)
            val owner = fixture.createEmployee(businessId, ownerId)

            whenn()
            fixture.runMigrationAgain()
            val migrated = fixture.employee(businessId, owner.id)

            then()
            val businessWeek = fixture.businessSchedule(businessId).workingWeek()
            assertTrue(migrated.followsBusinessSchedule)
            assertTrue(migrated.schedule.sameAs(businessWeek.copy(dayOffs = fixture.vacation)))
        }

    @Test
    fun `should leave the owner of a business with two employees as they are`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val ownerId = Uuid.random()
        val businessId = fixture.createBusiness(ownerId)
        val owner = fixture.createEmployee(businessId, ownerId)
        fixture.createEmployee(businessId, Uuid.random())

        whenn()
        fixture.runMigrationAgain()
        val migrated = fixture.employee(businessId, owner.id)

        then()
        assertFalse(migrated.followsBusinessSchedule)
        assertTrue(migrated.schedule.sameAs(fixture.ownHours))
    }

    @Test
    fun `should leave an only employee who is not the owner as they are`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.createBusiness(Uuid.random())
        val employee = fixture.createEmployee(businessId, Uuid.random())

        whenn()
        fixture.runMigrationAgain()
        val migrated = fixture.employee(businessId, employee.id)

        then()
        assertFalse(migrated.followsBusinessSchedule)
        assertTrue(migrated.schedule.sameAs(fixture.ownHours))
    }
}
