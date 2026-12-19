package com.bookk.business.data.datasource

import com.bookk.business.domain.api.business.entity.BusinessUpdateModel
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.entity.ScheduleFollowing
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
import library.schedule.ExtraWorkDay
import library.schedule.Schedule
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import kotlin.time.Instant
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
        val fullSchedule = Schedule().copy(
            dayOffs = listOf(DayOffRange(LocalDate(2027, 12, 24), LocalDate(2027, 12, 26))),
            extraWorkDays = listOf(
                ExtraWorkDay(LocalDate(2027, 3, 13), listOf(WorkHour(LocalTime(10, 0), LocalTime(16, 0)))),
            ),
        )

        suspend fun createBusiness(ownerId: Uuid): Uuid = suspendTransaction(db = database) {
            val id = businesses.createBusiness(ownerId, "Salon", "USD", TimeZone.UTC).id
            businesses.updateBusiness(scheduleUpdate(id), Instant.parse("2027-01-01T00:00:00Z"))
            id
        }

        private fun scheduleUpdate(id: Uuid): BusinessUpdateModel {
            return BusinessUpdateModel(
                id = id,
                name = null,
                description = null,
                address = null,
                location = null,
                currencyCode = null,
                timeZone = null,
                socials = null,
                schedule = fullSchedule,
                clientDataRetentionMonths = null,
            )
        }

        suspend fun createEmployee(
            businessId: Uuid,
            userId: Uuid,
            schedule: Schedule = ownHours,
        ): Employee = suspendTransaction(db = database) {
            employees.createEmployee(Employee.stub(businessId = businessId, userId = userId, schedule = schedule))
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
    fun `should make an owner who is the only employee follow an exact copy of the full business schedule`() =
        runIntegrationTest {
            given()
            val fixture = SutFixture()
            val ownerId = Uuid.random()
            val businessId = fixture.createBusiness(ownerId)
            val owner = fixture.createEmployee(businessId, ownerId, fixture.ownHours.copy(dayOffs = emptyList()))

            whenn()
            fixture.runMigrationAgain()
            val migrated = fixture.employee(businessId, owner.id)

            then()
            assertEquals(ScheduleFollowing.FULL, migrated.scheduleFollowing)
            assertTrue(migrated.schedule.sameAs(fixture.businessSchedule(businessId)))
        }

    @Test
    fun `should make an only owner with own days off follow the business working week and keep the days off`() =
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
            assertEquals(ScheduleFollowing.WORKING_WEEK, migrated.scheduleFollowing)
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
        assertEquals(ScheduleFollowing.OWN, migrated.scheduleFollowing)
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
        assertEquals(ScheduleFollowing.OWN, migrated.scheduleFollowing)
        assertTrue(migrated.schedule.sameAs(fixture.ownHours))
    }
}
