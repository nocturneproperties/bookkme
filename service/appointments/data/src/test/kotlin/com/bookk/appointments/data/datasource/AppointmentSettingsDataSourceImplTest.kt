package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.appointments.data.orm.table.SettingsTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentSettingsUpdate
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.ClientReminders
import com.bookk.appointments.domain.api.entity.ReminderOffset
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import library.schedule.DayOffRange
import library.schedule.Schedule
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class AppointmentSettingsDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(
            AppointmentBusinessTable,
            SettingsTable,
            WorkingHoursTable,
            DayOffsTable,
            ExtraWorkDaysTable,
        )
        val sut = AppointmentSettingsDataSourceImpl()
        val subscriptionSut = AppointmentSubscriptionDataSourceImpl()
        lateinit var businessId: Uuid

        suspend fun setup(schedule: Schedule = Schedule()) {
            val snapshot = BusinessSnapshot.stub(schedule = schedule)
            suspendTransaction { subscriptionSut.attachBusiness(snapshot) }
            businessId = snapshot.id
        }
    }

    @Test
    fun `should create settings and retrieve by business id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val settings = AppointmentSettings.stub(fixture.businessId)

        whenn()
        val created = suspendTransaction { fixture.sut.create(settings) }
        val found = suspendTransaction { fixture.sut.get(fixture.businessId) }

        then()
        assertNotNull(found)
        assertEquals(fixture.businessId, found!!.businessId)
        assertEquals(settings.inBetweenBreakInMinutes, created.inBetweenBreakInMinutes)
    }

    @Test
    fun `should give new settings the default pending request limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        suspendTransaction {
            fixture.sut.create(AppointmentSettings.stub(fixture.businessId).copy(maxPendingRequestsPerClient = 1))
        }
        val found = suspendTransaction { fixture.sut.getForUpdate(fixture.businessId) }

        then()
        assertEquals(AppointmentSettings.DEFAULT_MAX_PENDING_REQUESTS_PER_CLIENT, found!!.maxPendingRequestsPerClient)
    }

    @Test
    fun `should read the pending request limit stored for the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        suspendTransaction {
            SettingsTable.update({ SettingsTable.businessId eq fixture.businessId }) {
                it[maxPendingRequestsPerClient] = 25
            }
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getForUpdate(fixture.businessId) }

        then()
        assertEquals(25, found!!.maxPendingRequestsPerClient)
    }

    @Test
    fun `should keep the stored pending request limit when updating settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        suspendTransaction {
            SettingsTable.update({ SettingsTable.businessId eq fixture.businessId }) {
                it[maxPendingRequestsPerClient] = 25
            }
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(
                AppointmentSettingsUpdate(
                    businessId = fixture.businessId,
                    inBetweenBreakInMinutes = 5,
                    appointmentNote = "",
                    automaticApproval = true,
                    automaticCompletion = null,
                    clientReminders = null,
                    onlineBookingPaused = null,
                    maxBookingDaysAhead = null,
                    minBookingNoticeMinutes = null,
                ),
            )
        }

        then()
        assertEquals(25, updated.maxPendingRequestsPerClient)
    }

    @Test
    fun `should return null when settings not found for business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val found = suspendTransaction { fixture.sut.get(fixture.businessId) }

        then()
        assertNull(found)
    }

    @Test
    fun `should update settings and persist changes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(
                AppointmentSettingsUpdate.stub(
                    businessId = fixture.businessId,
                    inBetweenBreakInMinutes = 20,
                    appointmentNote = "Updated note",
                ),
            )
        }

        then()
        assertEquals(20, updated.inBetweenBreakInMinutes)
        assertEquals("Updated note", updated.appointmentNote)
    }

    @Test
    fun `should enable automatic completion for new settings by default`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        then()
        assertTrue(suspendTransaction { fixture.sut.get(fixture.businessId) }!!.automaticCompletion)
    }

    @Test
    fun `should update automatic completion`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(
                AppointmentSettingsUpdate.stub(businessId = fixture.businessId, automaticCompletion = false),
            )
        }

        then()
        assertFalse(updated.automaticCompletion)
        assertFalse(suspendTransaction { fixture.sut.get(fixture.businessId) }!!.automaticCompletion)
    }

    @Test
    fun `should keep automatic completion when update omits it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction {
            fixture.sut.create(AppointmentSettings.stub(fixture.businessId).copy(automaticCompletion = false))
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(
                AppointmentSettingsUpdate.stub(businessId = fixture.businessId, automaticCompletion = null),
            )
        }

        then()
        assertFalse(updated.automaticCompletion)
    }

    @Test
    fun `should lock the settings row while updating it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        val capturedSql = CapturingSqlLogger()

        whenn()
        suspendTransaction {
            addLogger(capturedSql)
            fixture.sut.update(AppointmentSettingsUpdate.stub(businessId = fixture.businessId))
        }

        then()
        val selects = capturedSql.statements.filter { it.startsWith("SELECT", ignoreCase = true) }
        assertTrue(selects.any { it.contains("FOR UPDATE", ignoreCase = true) })
    }

    @Test
    fun `should expose the business schedule on the settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.SATURDAY),
            workingHours = mapOf(
                DayOfWeek.SATURDAY to listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0))),
            ),
            dayOffs = listOf(DayOffRange(LocalDate(2099, 12, 30), LocalDate(2099, 12, 31))),
        )
        val dayOffs = schedule.dayOffs
        fixture.setup(schedule = schedule)
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        whenn()
        val found = suspendTransaction { fixture.sut.get(fixture.businessId) }

        then()
        assertEquals(listOf(DayOfWeek.SATURDAY), found!!.schedule.activeDays())
        assertEquals(
            listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0))),
            found.schedule[DayOfWeek.SATURDAY].workingTime,
        )
        assertEquals(dayOffs, found.schedule.dayOffs)
    }

    @Test
    fun `should keep the business schedule when updating settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(
                AppointmentSettingsUpdate.stub(businessId = fixture.businessId, appointmentNote = "Updated note"),
            )
        }

        then()
        assertEquals(created.schedule.activeDays().sorted(), updated.schedule.activeDays().sorted())
        assertEquals(
            created.schedule[DayOfWeek.MONDAY].workingTime,
            updated.schedule[DayOfWeek.MONDAY].workingTime,
        )
    }

    @Test
    fun `should retrieve settings for update with lock`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        whenn()
        val found = suspendTransaction { fixture.sut.getForUpdate(fixture.businessId) }

        then()
        assertNotNull(found)
        assertEquals(fixture.businessId, found!!.businessId)
    }

    @Test
    fun `should return null from getForUpdate when settings not found`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val found = suspendTransaction { fixture.sut.getForUpdate(fixture.businessId) }

        then()
        assertNull(found)
    }

    @Test
    fun `should store the client reminders of new settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val reminders = ClientReminders(listOf(ReminderOffset.TWO_HOURS, ReminderOffset.TWO_DAYS))

        whenn()
        suspendTransaction {
            fixture.sut.create(AppointmentSettings.stub(fixture.businessId).copy(clientReminders = reminders))
        }
        val found = suspendTransaction { fixture.sut.get(fixture.businessId) }

        then()
        assertEquals(reminders, found!!.clientReminders)
    }

    @Test
    fun `should replace client reminders on update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        val reminders = ClientReminders(listOf(ReminderOffset.ONE_HOUR))

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(AppointmentSettingsUpdate.stub(fixture.businessId, clientReminders = reminders))
        }

        then()
        assertEquals(reminders, updated.clientReminders)
    }

    @Test
    fun `should turn client reminders off with an empty list`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        whenn()
        suspendTransaction {
            fixture.sut.update(
                AppointmentSettingsUpdate.stub(fixture.businessId, clientReminders = ClientReminders(emptyList())),
            )
        }
        val found = suspendTransaction { fixture.sut.get(fixture.businessId) }

        then()
        assertEquals(ClientReminders(emptyList()), found!!.clientReminders)
    }

    @Test
    fun `should keep client reminders when the update has none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val reminders = ClientReminders(listOf(ReminderOffset.ONE_DAY, ReminderOffset.ONE_HOUR))
        suspendTransaction {
            fixture.sut.create(AppointmentSettings.stub(fixture.businessId).copy(clientReminders = reminders))
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(AppointmentSettingsUpdate.stub(fixture.businessId, clientReminders = null))
        }

        then()
        assertEquals(ClientReminders(listOf(ReminderOffset.ONE_HOUR, ReminderOffset.ONE_DAY)), updated.clientReminders)
    }

    @Test
    fun `should take online bookings in new settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        then()
        assertEquals(false, suspendTransaction { fixture.sut.get(fixture.businessId) }?.onlineBookingPaused)
    }

    @Test
    fun `should pause online booking and resume it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        val pause = AppointmentSettingsUpdate.stub(businessId = fixture.businessId, onlineBookingPaused = true)
        val resume = AppointmentSettingsUpdate.stub(businessId = fixture.businessId, onlineBookingPaused = false)

        whenn()
        val paused = suspendTransaction { fixture.sut.update(pause) }
        val storedWhilePaused = suspendTransaction { fixture.sut.getForUpdate(fixture.businessId) }
        val resumed = suspendTransaction { fixture.sut.update(resume) }

        then()
        assertEquals(true, paused.onlineBookingPaused)
        assertEquals(true, storedWhilePaused?.onlineBookingPaused)
        assertEquals(false, resumed.onlineBookingPaused)
    }

    @Test
    fun `should keep online booking paused when the update leaves it out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        suspendTransaction {
            fixture.sut.update(AppointmentSettingsUpdate.stub(fixture.businessId, onlineBookingPaused = true))
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(AppointmentSettingsUpdate.stub(fixture.businessId, appointmentNote = "New note"))
        }

        then()
        assertEquals(true, updated.onlineBookingPaused)
    }

    @Test
    fun `should let clients of new settings book two years ahead`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        then()
        val stored = suspendTransaction { fixture.sut.get(fixture.businessId) }
        assertEquals(AppointmentSettings.MAX_BOOKING_DAYS_AHEAD, stored?.maxBookingDaysAhead)
    }

    @Test
    fun `should store the booking limit and raise it again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        val limit = AppointmentSettingsUpdate.stub(businessId = fixture.businessId, maxBookingDaysAhead = 60)
        val raise = AppointmentSettingsUpdate.stub(businessId = fixture.businessId, maxBookingDaysAhead = 90)

        whenn()
        val limited = suspendTransaction { fixture.sut.update(limit) }
        val storedWhileLimited = suspendTransaction { fixture.sut.getForUpdate(fixture.businessId) }
        val raised = suspendTransaction { fixture.sut.update(raise) }

        then()
        assertEquals(60, limited.maxBookingDaysAhead)
        assertEquals(60, storedWhileLimited?.maxBookingDaysAhead)
        assertEquals(90, raised.maxBookingDaysAhead)
    }

    @Test
    fun `should keep the booking limit when the update leaves it out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        suspendTransaction {
            fixture.sut.update(AppointmentSettingsUpdate.stub(fixture.businessId, maxBookingDaysAhead = 30))
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(AppointmentSettingsUpdate.stub(fixture.businessId, appointmentNote = "New note"))
        }

        then()
        assertEquals(30, updated.maxBookingDaysAhead)
    }

    @Test
    fun `should need no booking notice in new settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }

        then()
        val stored = suspendTransaction { fixture.sut.get(fixture.businessId) }
        assertEquals(0, stored?.minBookingNoticeMinutes)
    }

    @Test
    fun `should store the booking notice and turn it off again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        val notice = AppointmentSettingsUpdate.stub(businessId = fixture.businessId, minBookingNoticeMinutes = 120)
        val none = AppointmentSettingsUpdate.stub(businessId = fixture.businessId, minBookingNoticeMinutes = 0)

        whenn()
        val withNotice = suspendTransaction { fixture.sut.update(notice) }
        val storedWithNotice = suspendTransaction { fixture.sut.getForUpdate(fixture.businessId) }
        val withoutNotice = suspendTransaction { fixture.sut.update(none) }

        then()
        assertEquals(120, withNotice.minBookingNoticeMinutes)
        assertEquals(120, storedWithNotice?.minBookingNoticeMinutes)
        assertEquals(0, withoutNotice.minBookingNoticeMinutes)
    }

    @Test
    fun `should keep the booking notice when the update leaves it out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(AppointmentSettings.stub(fixture.businessId)) }
        suspendTransaction {
            fixture.sut.update(AppointmentSettingsUpdate.stub(fixture.businessId, minBookingNoticeMinutes = 45))
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(AppointmentSettingsUpdate.stub(fixture.businessId, appointmentNote = "New note"))
        }

        then()
        assertEquals(45, updated.minBookingNoticeMinutes)
    }
}
