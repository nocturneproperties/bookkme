package com.bookk.business.data.datasource

import com.bookk.business.data.orm.table.BusinessTable
import com.bookk.business.domain.api.business.entity.BusinessUpdateModel
import com.bookk.core.data.database.createDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import library.schedule.DayOfWeekSchedule
import library.schedule.DayOffRange
import library.schedule.Schedule
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class BusinessScheduleSetMigrationMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val MIGRATION = "/db/migration/business/V23__migration_script.sql"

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
        val businesses = BusinessDataSourceImpl()

        suspend fun businessWith(schedule: Schedule?): Uuid {
            val created = suspendTransaction(db = database) {
                businesses.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC)
            }
            if (schedule != null) {
                suspendTransaction(db = database) {
                    businesses.updateBusiness(scheduleUpdate(created.id, schedule), Clock.System.now())
                }
            }
            return created.id
        }

        fun forgetEverySavedSchedule() {
            transaction(db = database) { BusinessTable.update { it[scheduleSet] = false } }
        }

        fun markScheduleSet(id: Uuid) {
            transaction(db = database) { BusinessTable.update({ BusinessTable.id eq id }) { it[scheduleSet] = true } }
        }

        fun backfillTwice() {
            val backfill = checkNotNull(javaClass.getResource(MIGRATION)).readText()
                .split(";")
                .map { it.trim() }
                .single { it.startsWith("UPDATE business") }
            transaction(db = database) {
                exec(backfill)
                exec(backfill)
            }
        }

        fun scheduleSet(): Map<Uuid, Boolean> = transaction(db = database) {
            BusinessTable.select(BusinessTable.id, BusinessTable.scheduleSet)
                .associate { it[BusinessTable.id].value to it[BusinessTable.scheduleSet] }
        }

        private fun scheduleUpdate(id: Uuid, schedule: Schedule): BusinessUpdateModel {
            return BusinessUpdateModel(
                id = id,
                name = null,
                description = null,
                address = null,
                location = null,
                currencyCode = null,
                timeZone = null,
                socials = null,
                schedule = schedule,
                clientDataRetentionMonths = null,
            )
        }
    }

    private fun Schedule.withDay(day: DayOfWeek, isActive: Boolean, vararg hours: WorkHour): Schedule {
        return copy(days = days + (day to DayOfWeekSchedule(workingTime = hours.toList(), isActive = isActive)))
    }

    @Test
    fun `should mark set only the businesses whose stored schedule differs from the default`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val nineToFive = WorkHour.NINE_TO_FIVE
        val untouched = fixture.businessWith(schedule = null)
        val savedDefault = fixture.businessWith(Schedule())
        val saturdayOpen = fixture.businessWith(Schedule().withDay(DayOfWeek.SATURDAY, isActive = true, nineToFive))
        val mondayLater = fixture.businessWith(
            Schedule().withDay(DayOfWeek.MONDAY, isActive = true, WorkHour(LocalTime(10, 0), LocalTime(17, 0))),
        )
        val mondaySplit = fixture.businessWith(
            Schedule().withDay(
                DayOfWeek.MONDAY,
                isActive = true,
                WorkHour(LocalTime(9, 0), LocalTime(12, 0)),
                WorkHour(LocalTime(13, 0), LocalTime(17, 0)),
            ),
        )
        val sundayWithoutHours = fixture.businessWith(Schedule().withDay(DayOfWeek.SUNDAY, isActive = false))
        val dayOff = fixture.businessWith(
            Schedule().copy(dayOffs = listOf(DayOffRange(LocalDate(2099, 1, 1), LocalDate(2099, 1, 2)))),
        )
        val alreadySet = fixture.businessWith(schedule = null)
        fixture.forgetEverySavedSchedule()
        fixture.markScheduleSet(alreadySet)

        whenn()
        fixture.backfillTwice()

        then()
        val expected = mapOf(
            untouched to false,
            savedDefault to false,
            saturdayOpen to true,
            mondayLater to true,
            mondaySplit to true,
            sundayWithoutHours to true,
            dayOff to true,
            alreadySet to true,
        )
        assertEquals(expected, fixture.scheduleSet())
    }
}
