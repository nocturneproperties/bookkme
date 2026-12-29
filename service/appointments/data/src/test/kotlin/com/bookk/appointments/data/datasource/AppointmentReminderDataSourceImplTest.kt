package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentPermissionGrantsTable
import com.bookk.appointments.data.orm.table.AppointmentServicesTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.data.orm.table.BusinessDaySummaryDoneTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentServicesTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentTable
import com.bookk.appointments.data.orm.table.SentDaySummaryTable
import com.bookk.appointments.data.orm.table.SentReminderTable
import com.bookk.appointments.data.orm.table.SettingsTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.BusinessSchedule
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.ClientReminders
import com.bookk.appointments.domain.api.entity.ClientSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeDay
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.ReminderKind
import com.bookk.appointments.domain.api.entity.ReminderOffset
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import library.permissions.ResourcePermission
import library.schedule.DayOffRange
import library.schedule.ExtraWorkDay
import library.schedule.Schedule
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentReminderDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(
            AppointmentBusinessTable,
            WorkingHoursTable,
            DayOffsTable,
            ExtraWorkDaysTable,
            SettingsTable,
            AppointmentTable,
            AppointmentServicesTable,
            PriceAdjustmentTable,
            PriceAdjustmentServicesTable,
            AppointmentPermissionGrantsTable,
            SentReminderTable,
            SentDaySummaryTable,
            BusinessDaySummaryDoneTable,
        )
        val sut = AppointmentReminderDataSourceImpl()
        val subscriptionSut = AppointmentSubscriptionDataSourceImpl()
        val settingsSut = AppointmentSettingsDataSourceImpl()
        val appointmentSut = AppointmentDataSourceImpl(testSnapshotCipher())
        val permissionSut = AppointmentPermissionDataSourceImpl()
        val start = Instant.parse("2027-03-11T10:00:00Z")
        val dayOff = DayOffRange(LocalDate(2027, 3, 20), LocalDate(2027, 3, 21))

        suspend fun business(
            reminders: List<ReminderOffset> = listOf(ReminderOffset.ONE_DAY),
            timeZone: TimeZone = TimeZone.UTC,
            name: String = "Studio",
            schedule: Schedule = Schedule(),
        ): BusinessSnapshot {
            val snapshot = BusinessSnapshot.stub(
                timeZone = timeZone,
                name = name,
                address = "Main street 1",
                schedule = schedule,
            )
            suspendTransaction {
                subscriptionSut.attachBusiness(snapshot)
                settingsSut.create(
                    AppointmentSettings.stub(snapshot.id).copy(clientReminders = ClientReminders(reminders)),
                )
            }
            return snapshot
        }

        suspend fun book(
            businessId: Uuid,
            date: Instant = start,
            clientUserId: Uuid? = Uuid.random(),
            employeeUserId: Uuid = Uuid.random(),
            status: AppointmentStatus = AppointmentStatus.SCHEDULED,
        ): Appointment {
            val stub = Appointment.stub(businessId = businessId, date = date)
            val appointment = stub.copy(
                client = ClientSnapshot.stub(userId = clientUserId),
                employee = EmployeeSnapshot.stub(userId = employeeUserId),
                services = listOf(ServiceSnapshot.stub().copy(name = "Haircut")),
            )
            return suspendTransaction {
                val created = appointmentSut.create(appointment)
                AppointmentTable.update({ AppointmentTable.id eq created.id }) { it[this.status] = status }
                created
            }
        }

        suspend fun changedAt(appointmentId: Uuid, at: Instant) {
            suspendTransaction {
                AppointmentTable.update({ AppointmentTable.id eq appointmentId }) { it[updatedAt] = at }
            }
        }

        suspend fun clientCandidates(kind: ReminderKind = ReminderKind.CLIENT_ONE_DAY) = suspendTransaction {
            sut.getClientReminderCandidates(kind, (start - 1.minutes)..(start + 1.minutes))
        }

        suspend fun employeeCandidates() = suspendTransaction {
            sut.getEmployeeReminderCandidates((start - 1.minutes)..(start + 1.minutes))
        }

        suspend fun suspend(employeeUserId: Uuid, businessId: Uuid) {
            suspendTransaction {
                permissionSut.setPermission(
                    employeeUserId,
                    businessId,
                    ResourcePermission.NONE,
                    suspended = true,
                    updatedAt = null,
                )
            }
        }

        suspend fun employeeDays(businessIds: List<Uuid>, day: LocalDate = LocalDate(2027, 3, 11)) =
            suspendTransaction {
                sut.getEmployeeDays(
                    businessIds,
                    day,
                    Instant.parse("2027-03-11T00:00:00Z")..<Instant.parse("2027-03-12T00:00:00Z"),
                )
            }
    }

    @Test
    fun `should find a scheduled appointment of a client with an account in the window`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val appointment = fixture.book(business.id)

        whenn()
        val candidates = fixture.clientCandidates()

        then()
        val candidate = candidates.single()
        assertEquals(appointment.id, candidate.appointmentId)
        assertEquals(business.id, candidate.businessId)
        assertEquals(appointment.client.userId, candidate.recipientUserId)
        assertEquals(fixture.start, candidate.from)
        assertEquals(appointment.dateEnd, candidate.to)
        assertEquals(TimeZone.UTC, candidate.timeZone)
        assertEquals("Studio", candidate.businessName)
        assertEquals("Main street 1", candidate.address)
        assertEquals(listOf("Haircut"), candidate.serviceNames)
    }

    @Test
    fun `should give the time the appointment was booked when it was never changed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val before = Clock.System.now()
        fixture.book(fixture.business().id)

        whenn()
        val candidate = fixture.clientCandidates().single()

        then()
        assertTrue(candidate.changedAt >= before - 1.minutes)
    }

    @Test
    fun `should give the time the appointment was last changed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointment = fixture.book(fixture.business().id)
        val changedAt = Instant.parse("2027-03-10T09:00:00Z")
        fixture.changedAt(appointment.id, changedAt)

        whenn()
        val candidate = fixture.clientCandidates().single()

        then()
        assertEquals(changedAt, candidate.changedAt)
    }

    @Test
    fun `should skip appointments outside the window`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        fixture.book(business.id, date = fixture.start + 2.minutes)
        fixture.book(business.id, date = fixture.start - 2.minutes)

        whenn()
        val candidates = fixture.clientCandidates()

        then()
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `should skip appointments that are no longer scheduled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        fixture.book(business.id, status = AppointmentStatus.CANCELLED)
        fixture.book(business.id, status = AppointmentStatus.COMPLETED)
        fixture.book(business.id, status = AppointmentStatus.NO_SHOW)

        whenn()
        val candidates = fixture.clientCandidates()

        then()
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `should skip clients without an account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.book(fixture.business().id, clientUserId = null)

        whenn()
        val candidates = fixture.clientCandidates()

        then()
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `should only find businesses that chose the reminder`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val twoHours = fixture.book(fixture.business(listOf(ReminderOffset.TWO_HOURS, ReminderOffset.ONE_DAY)).id)
        fixture.book(fixture.business(listOf(ReminderOffset.ONE_DAY)).id)
        fixture.book(fixture.business(emptyList()).id)

        whenn()
        val candidates = fixture.clientCandidates(ReminderKind.CLIENT_TWO_HOURS)

        then()
        assertEquals(listOf(twoHours.id), candidates.map { it.appointmentId })
    }

    @Test
    fun `should skip a reminder already claimed for the appointment's start`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointment = fixture.book(fixture.business().id)
        suspendTransaction { fixture.sut.claimReminder(appointment.id, ReminderKind.CLIENT_ONE_DAY, fixture.start) }

        whenn()
        val candidates = fixture.clientCandidates()

        then()
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `should find the appointment again once it moved to another start`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointment = fixture.book(fixture.business().id)
        val earlierStart = fixture.start + 3.days
        suspendTransaction { fixture.sut.claimReminder(appointment.id, ReminderKind.CLIENT_ONE_DAY, earlierStart) }

        whenn()
        val candidates = fixture.clientCandidates()

        then()
        assertEquals(listOf(appointment.id), candidates.map { it.appointmentId })
    }

    @Test
    fun `should not count a reminder of another kind as claimed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointment = fixture.book(fixture.business().id)
        suspendTransaction {
            fixture.sut.claimReminder(appointment.id, ReminderKind.EMPLOYEE_BEFORE_APPOINTMENT, fixture.start)
        }

        whenn()
        val candidates = fixture.clientCandidates()

        then()
        assertEquals(1, candidates.size)
    }

    @Test
    fun `should claim a reminder only once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointment = fixture.book(fixture.business().id)

        whenn()
        val first = suspendTransaction {
            fixture.sut.claimReminder(appointment.id, ReminderKind.CLIENT_ONE_DAY, fixture.start)
        }
        val second = suspendTransaction {
            fixture.sut.claimReminder(appointment.id, ReminderKind.CLIENT_ONE_DAY, fixture.start)
        }

        then()
        assertTrue(first)
        assertFalse(second)
    }

    @Test
    fun `should find the scheduled appointments of every employee in the window`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val employeeUserId = Uuid.random()
        val appointment = fixture.book(business.id, employeeUserId = employeeUserId, clientUserId = null)
        fixture.book(business.id, date = fixture.start + 2.hours)
        fixture.book(business.id, status = AppointmentStatus.CANCELLED)

        whenn()
        val candidates = fixture.employeeCandidates()

        then()
        val candidate = candidates.single()
        assertEquals(appointment.id, candidate.appointmentId)
        assertEquals(employeeUserId, candidate.recipientUserId)
        assertEquals(listOf("Haircut"), candidate.serviceNames)
    }

    @Test
    fun `should not remind a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val employeeUserId = Uuid.random()
        fixture.suspend(employeeUserId, business.id)
        fixture.book(business.id, employeeUserId = employeeUserId)

        whenn()
        val candidates = fixture.employeeCandidates()

        then()
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `should skip an employee reminder already claimed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeUserId = Uuid.random()
        val appointment = fixture.book(fixture.business().id, employeeUserId = employeeUserId)
        suspendTransaction {
            fixture.sut.claimReminder(appointment.id, ReminderKind.EMPLOYEE_BEFORE_APPOINTMENT, fixture.start)
        }

        whenn()
        val candidates = fixture.employeeCandidates()

        then()
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `should read every business's time zone and working week`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val kyiv = TimeZone.of("Europe/Kyiv")
        val week = Schedule(
            workingDays = listOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
            workingHours = mapOf(
                DayOfWeek.MONDAY to listOf(WorkHour(LocalTime(9, 0), LocalTime(17, 0))),
                DayOfWeek.WEDNESDAY to listOf(
                    WorkHour(LocalTime(9, 0), LocalTime(12, 0)),
                    WorkHour(LocalTime(13, 0), LocalTime(20, 0)),
                ),
            ),
        )
        val first = fixture.business(timeZone = kyiv, schedule = week)
        val second = fixture.business(schedule = Schedule.empty())

        whenn()
        val schedules = suspendTransaction { fixture.sut.getBusinessSchedules(LocalDate(2027, 3, 9), fixture.start) }

        then()
        assertEquals(
            setOf(
                BusinessSchedule(first.id, kyiv, week),
                BusinessSchedule(second.id, TimeZone.UTC, Schedule.empty()),
            ),
            schedules.map { it.copy(schedule = it.schedule.withSortedHours()) }.toSet(),
        )
    }

    @Test
    fun `should read only day offs that end on or after the given day`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val past = DayOffRange(LocalDate(2027, 3, 1), LocalDate(2027, 3, 8))
        val endingThatDay = DayOffRange(LocalDate(2027, 3, 5), LocalDate(2027, 3, 9))
        val coming = DayOffRange(LocalDate(2027, 3, 10), LocalDate(2027, 3, 12))
        val business = fixture.business(schedule = Schedule().copy(dayOffs = listOf(past, endingThatDay, coming)))

        whenn()
        val schedules = suspendTransaction { fixture.sut.getBusinessSchedules(LocalDate(2027, 3, 9), fixture.start) }

        then()
        val dayOffs = schedules.single { it.businessId == business.id }.schedule.dayOffs
        assertEquals(setOf(endingThatDay, coming), dayOffs.toSet())
    }

    @Test
    fun `should read only extra working days on or after the given day`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val hours = listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))
        val past = ExtraWorkDay(LocalDate(2027, 3, 8), hours)
        val thatDay = ExtraWorkDay(LocalDate(2027, 3, 9), hours)
        val coming = ExtraWorkDay(LocalDate(2027, 3, 14), hours)
        val business = fixture.business(schedule = Schedule().copy(extraWorkDays = listOf(past, thatDay, coming)))

        whenn()
        val schedules = suspendTransaction { fixture.sut.getBusinessSchedules(LocalDate(2027, 3, 9), fixture.start) }

        then()
        val extraWorkDays = schedules.single { it.businessId == business.id }.schedule.extraWorkDays
        assertEquals(setOf(thatDay, coming), extraWorkDays.toSet())
    }

    @Test
    fun `should count each employee's scheduled appointments of the day per business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business(name = "Salon")
        val employeeUserId = Uuid.random()
        fixture.book(business.id, date = Instant.parse("2027-03-11T14:00:00Z"), employeeUserId = employeeUserId)
        fixture.book(business.id, date = Instant.parse("2027-03-11T09:30:00Z"), employeeUserId = employeeUserId)
        fixture.book(
            business.id,
            date = Instant.parse("2027-03-11T08:00:00Z"),
            employeeUserId = employeeUserId,
            status = AppointmentStatus.CANCELLED,
        )
        fixture.book(business.id, date = Instant.parse("2027-03-12T09:00:00Z"), employeeUserId = employeeUserId)

        whenn()
        val days = fixture.employeeDays(listOf(business.id))

        then()
        assertEquals(
            listOf(EmployeeDay(employeeUserId, business.id, "Salon", 2, Instant.parse("2027-03-11T09:30:00Z"))),
            days,
        )
    }

    @Test
    fun `should give each employee and business their own day`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val first = fixture.business()
        val second = fixture.business()
        val employeeUserId = Uuid.random()
        val colleague = Uuid.random()
        fixture.book(first.id, employeeUserId = employeeUserId)
        fixture.book(second.id, employeeUserId = employeeUserId)
        fixture.book(first.id, employeeUserId = colleague)

        whenn()
        val days = fixture.employeeDays(listOf(first.id, second.id))

        then()
        assertEquals(
            setOf(employeeUserId to first.id, employeeUserId to second.id, colleague to first.id),
            days.map { it.employeeUserId to it.businessId }.toSet(),
        )
    }

    @Test
    fun `should leave out businesses not asked for`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val asked = fixture.business()
        fixture.book(asked.id)
        fixture.book(fixture.business().id)

        whenn()
        val days = fixture.employeeDays(listOf(asked.id))

        then()
        assertEquals(listOf(asked.id), days.map { it.businessId })
    }

    @Test
    fun `should find no days for no businesses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.book(fixture.business().id)

        whenn()
        val days = fixture.employeeDays(emptyList())

        then()
        assertTrue(days.isEmpty())
    }

    @Test
    fun `should leave out days already summarized and suspended employees`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val summarized = Uuid.random()
        val suspended = Uuid.random()
        val waiting = Uuid.random()
        listOf(summarized, suspended, waiting).forEach { fixture.book(business.id, employeeUserId = it) }
        fixture.suspend(suspended, business.id)
        suspendTransaction { fixture.sut.claimDaySummary(summarized, business.id, LocalDate(2027, 3, 11)) }
        suspendTransaction { fixture.sut.claimDaySummary(waiting, business.id, LocalDate(2027, 3, 10)) }

        whenn()
        val days = fixture.employeeDays(listOf(business.id))

        then()
        assertEquals(listOf(waiting), days.map { it.employeeUserId })
    }

    @Test
    fun `should leave out businesses summarized for a day that has not started yet`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val summarized = fixture.business(schedule = Schedule().copy(dayOffs = listOf(fixture.dayOff)))
        val summarizedEarlier = fixture.business(schedule = Schedule().copy(dayOffs = listOf(fixture.dayOff)))
        val waiting = fixture.business()
        suspendTransaction {
            fixture.sut.markDaySummarized(listOf(summarized.id), LocalDate(2027, 3, 12), fixture.start + 1.minutes)
            fixture.sut.markDaySummarized(listOf(summarizedEarlier.id), LocalDate(2027, 3, 11), fixture.start)
        }

        whenn()
        val schedules = suspendTransaction { fixture.sut.getBusinessSchedules(LocalDate(2027, 3, 9), fixture.start) }

        then()
        assertEquals(setOf(summarizedEarlier.id, waiting.id), schedules.map { it.businessId }.toSet())
        assertEquals(
            listOf(fixture.dayOff),
            schedules.single {
                it.businessId == summarizedEarlier.id
            }.schedule.dayOffs,
        )
    }

    @Test
    fun `should mark a business summarized for a day only once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val day = LocalDate(2027, 3, 12)
        val dayStartsAt = Instant.parse("2027-03-12T00:00:00Z")

        whenn()
        suspendTransaction {
            fixture.sut.markDaySummarized(listOf(business.id), day, dayStartsAt)
            fixture.sut.markDaySummarized(listOf(business.id), day, dayStartsAt)
        }

        then()
        val marked = suspendTransaction {
            BusinessDaySummaryDoneTable.selectAll().map { it[BusinessDaySummaryDoneTable.day] }
        }
        assertEquals(listOf(day), marked)
    }

    @Test
    fun `should mark nothing for no businesses`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        suspendTransaction { fixture.sut.markDaySummarized(emptyList(), LocalDate(2027, 3, 12), fixture.start) }

        then()
        assertTrue(suspendTransaction { BusinessDaySummaryDoneTable.selectAll().empty() })
    }

    @Test
    fun `should claim a day summary only once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val employeeUserId = Uuid.random()
        val day = LocalDate(2027, 3, 11)

        whenn()
        val first = suspendTransaction { fixture.sut.claimDaySummary(employeeUserId, business.id, day) }
        val second = suspendTransaction { fixture.sut.claimDaySummary(employeeUserId, business.id, day) }

        then()
        assertTrue(first)
        assertFalse(second)
    }

    @Test
    fun `should delete claims and summarized days before the cutoff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val appointment = fixture.book(business.id)
        val employeeUserId = Uuid.random()
        suspendTransaction {
            fixture.sut.claimReminder(appointment.id, ReminderKind.CLIENT_ONE_DAY, fixture.start - 1.hours)
            fixture.sut.claimReminder(appointment.id, ReminderKind.CLIENT_ONE_DAY, fixture.start)
            fixture.sut.claimDaySummary(employeeUserId, business.id, LocalDate(2027, 3, 10))
            fixture.sut.claimDaySummary(employeeUserId, business.id, LocalDate(2027, 3, 11))
            fixture.sut.markDaySummarized(listOf(business.id), LocalDate(2027, 3, 10), fixture.start - 1.days)
            fixture.sut.markDaySummarized(listOf(business.id), LocalDate(2027, 3, 11), fixture.start)
        }

        whenn()
        suspendTransaction { fixture.sut.deleteSentBefore(fixture.start) }

        then()
        val reminderStarts = suspendTransaction {
            SentReminderTable.selectAll().map { it[SentReminderTable.startsAt] }
        }
        val summaryDays = suspendTransaction {
            SentDaySummaryTable.selectAll().map { it[SentDaySummaryTable.day] }
        }
        val summarizedDays = suspendTransaction {
            BusinessDaySummaryDoneTable.selectAll().map { it[BusinessDaySummaryDoneTable.day] }
        }
        assertEquals(listOf(fixture.start), reminderStarts)
        assertEquals(listOf(LocalDate(2027, 3, 11)), summaryDays)
        assertEquals(listOf(LocalDate(2027, 3, 11)), summarizedDays)
    }

    private fun Schedule.withSortedHours(): Schedule {
        return copy(days = days.mapValues { (_, day) -> day.copy(workingTime = day.workingTime.sortedBy { it.from }) })
    }

    @Test
    fun `should not remind the erased employee of an appointment left without employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val left = fixture.book(business.id)
        val assigned = fixture.book(business.id)
        suspendTransaction { fixture.appointmentSut.markEmployeeRemoved(listOf(left.id)) }

        whenn()
        val candidates = fixture.employeeCandidates()

        then()
        assertEquals(listOf(assigned.id), candidates.map { it.appointmentId })
    }

    @Test
    fun `should leave appointments left without employee out of the day summaries`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val erased = Uuid.random()
        val waiting = Uuid.random()
        val left = fixture.book(business.id, employeeUserId = erased)
        fixture.book(business.id, employeeUserId = waiting)
        suspendTransaction { fixture.appointmentSut.markEmployeeRemoved(listOf(left.id)) }

        whenn()
        val days = fixture.employeeDays(listOf(business.id))

        then()
        assertEquals(listOf(waiting), days.map { it.employeeUserId })
    }

    @Test
    fun `should still remind the client of an appointment left without employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = fixture.business()
        val left = fixture.book(business.id)
        suspendTransaction { fixture.appointmentSut.markEmployeeRemoved(listOf(left.id)) }

        whenn()
        val candidates = fixture.clientCandidates()

        then()
        assertEquals(listOf(left.id), candidates.map { it.appointmentId })
    }
}
