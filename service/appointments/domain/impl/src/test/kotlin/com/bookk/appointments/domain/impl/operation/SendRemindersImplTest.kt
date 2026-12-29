package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.BusinessSchedule
import com.bookk.appointments.domain.api.entity.EmployeeDay
import com.bookk.appointments.domain.api.entity.ReminderCandidate
import com.bookk.appointments.domain.api.entity.ReminderKind
import com.bookk.appointments.domain.datasource.AppointmentReminderDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.TestClock
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import library.schedule.Schedule
import library.schedule.WorkHour
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SendRemindersImplTest {

    private class SutFixture(now: Instant = Instant.parse("2027-03-10T12:00:00Z")) {
        val reminderDataSource = mockk<AppointmentReminderDataSource>()
        val eventProducer = mockk<StandardEventProducer>()
        val transactionManager = mockk<TransactionManager>()
        val clock = TestClock(now)
        val sut = SendRemindersImpl(
            reminderDataSource,
            eventProducer,
            transactionManager,
            clock,
        )
        val sentEvents = mutableListOf<AppointmentEvent>()
        val sentInTransaction = mutableListOf<Boolean>()

        init {
            transactionManager.mockTransaction()
            coEvery { reminderDataSource.getClientReminderCandidates(any(), any()) } returns emptyList()
            coEvery { reminderDataSource.getEmployeeReminderCandidates(any()) } returns emptyList()
            coEvery { reminderDataSource.getBusinessSchedules(any(), any()) } returns emptyList()
            coEvery { reminderDataSource.getEmployeeDays(any(), any(), any()) } returns emptyList()
            coEvery { reminderDataSource.claimReminder(any(), any(), any()) } returns true
            coEvery { reminderDataSource.claimDaySummary(any(), any(), any()) } returns true
            coEvery { reminderDataSource.markDaySummarized(any(), any(), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent>(), any()) } coAnswers {
                sentEvents += firstArg<AppointmentEvent>()
                sentInTransaction += transactionManager.isInTransaction()
            }
        }

        fun clientCandidates(kind: ReminderKind, vararg candidates: ReminderCandidate) {
            coEvery { reminderDataSource.getClientReminderCandidates(kind, any()) } returns candidates.toList()
        }

        fun employeeDays(timeZone: TimeZone, vararg days: EmployeeDay, schedule: Schedule = Schedule()) {
            val businessIds = days.map { it.businessId }.distinct()
            coEvery { reminderDataSource.getBusinessSchedules(any(), any()) } returns businessIds.map {
                BusinessSchedule.stub(businessId = it, timeZone = timeZone, schedule = schedule)
            }
            coEvery { reminderDataSource.getEmployeeDays(businessIds, any(), any()) } returns days.toList()
        }

        fun reminders() = sentEvents.filterIsInstance<AppointmentEvent.Reminder>()

        fun employeeReminders() = sentEvents.filterIsInstance<AppointmentEvent.EmployeeReminder>()

        fun daySummaries() = sentEvents.filterIsInstance<AppointmentEvent.EmployeeDaySummary>()
    }

    @Test
    fun `should remind the client of an appointment whose reminder time has come`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val candidate = ReminderCandidate.stub(
            from = fixture.clock.now + 24.hours,
            changedAt = fixture.clock.now - 3.hours,
            serviceNames = listOf("Haircut", "Beard"),
        )
        fixture.clientCandidates(ReminderKind.CLIENT_ONE_DAY, candidate)

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.reminderDataSource.claimReminder(
                candidate.appointmentId,
                ReminderKind.CLIENT_ONE_DAY,
                candidate.from,
            )
        }
        assertEquals(
            listOf(
                AppointmentEvent.Reminder(
                    clientUserId = candidate.recipientUserId,
                    appointmentId = candidate.appointmentId,
                    businessId = candidate.businessId,
                    from = candidate.from,
                    to = candidate.to,
                    timeZone = candidate.timeZone,
                    businessName = candidate.businessName,
                    address = candidate.address,
                    serviceNames = listOf("Haircut", "Beard"),
                    idempotencyKey = "",
                    occurredAt = Instant.DISTANT_PAST,
                ),
            ),
            fixture.reminders().map { it.copy(idempotencyKey = "", occurredAt = Instant.DISTANT_PAST) },
        )
    }

    @Test
    fun `should look for client reminders of every kind in that kind's window`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut()

        then()
        ReminderKind.client.forEach { kind ->
            coVerify(exactly = 1) {
                fixture.reminderDataSource.getClientReminderCandidates(kind, kind.startsWithin(fixture.clock.now))
            }
        }
    }

    @Test
    fun `should not remind of an appointment booked or moved after its reminder time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val candidate = ReminderCandidate.stub(
            from = fixture.clock.now + 2.hours - 10.minutes,
            changedAt = fixture.clock.now - 5.minutes,
        )
        fixture.clientCandidates(ReminderKind.CLIENT_TWO_HOURS, candidate)

        whenn()
        fixture.sut()

        then()
        coVerify(exactly = 0) { fixture.reminderDataSource.claimReminder(any(), any(), any()) }
        assertTrue(fixture.sentEvents.isEmpty())
    }

    @Test
    fun `should not send a reminder that is already claimed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val candidate = ReminderCandidate.stub(
            from = fixture.clock.now + 1.hours,
            changedAt =
            fixture.clock.now - 1.hours,
        )
        fixture.clientCandidates(ReminderKind.CLIENT_ONE_HOUR, candidate)
        coEvery { fixture.reminderDataSource.claimReminder(candidate.appointmentId, any(), any()) } returns false

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.sentEvents.isEmpty())
    }

    @Test
    fun `should remind the employee of an appointment starting within fifteen minutes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val kind = ReminderKind.EMPLOYEE_BEFORE_APPOINTMENT
        val candidate = ReminderCandidate.stub(
            from = fixture.clock.now + 15.minutes,
            changedAt = fixture.clock.now - 1.hours,
            serviceNames = listOf("Manicure"),
        )
        coEvery {
            fixture.reminderDataSource.getEmployeeReminderCandidates(kind.startsWithin(fixture.clock.now))
        } returns listOf(candidate)

        whenn()
        fixture.sut()

        then()
        coVerify(exactly = 1) {
            fixture.reminderDataSource.claimReminder(candidate.appointmentId, kind, candidate.from)
        }
        assertEquals(
            listOf(
                AppointmentEvent.EmployeeReminder(
                    employeeUserId = candidate.recipientUserId,
                    appointmentId = candidate.appointmentId,
                    businessId = candidate.businessId,
                    from = candidate.from,
                    to = candidate.to,
                    timeZone = candidate.timeZone,
                    businessName = candidate.businessName,
                    serviceNames = listOf("Manicure"),
                    idempotencyKey = "",
                    occurredAt = Instant.DISTANT_PAST,
                ),
            ),
            fixture.employeeReminders().map { it.copy(idempotencyKey = "", occurredAt = Instant.DISTANT_PAST) },
        )
    }

    @Test
    fun `should send the day summary at six in the evening to an employee without settings`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T18:00:00Z"))
        val day = EmployeeDay.stub(appointmentCount = 4, firstStart = Instant.parse("2027-03-11T09:00:00Z"))
        fixture.employeeDays(TimeZone.UTC, day)

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.reminderDataSource.claimDaySummary(day.employeeUserId, day.businessId, LocalDate(2027, 3, 11))
        }
        assertEquals(
            listOf(
                AppointmentEvent.EmployeeDaySummary(
                    employeeUserId = day.employeeUserId,
                    businessId = day.businessId,
                    businessName = day.businessName,
                    timeZone = TimeZone.UTC,
                    date = LocalDate(2027, 3, 11),
                    appointmentCount = 4,
                    firstStart = Instant.parse("2027-03-11T09:00:00Z"),
                    idempotencyKey = "",
                    occurredAt = Instant.DISTANT_PAST,
                ),
            ),
            fixture.daySummaries().map { it.copy(idempotencyKey = "", occurredAt = Instant.DISTANT_PAST) },
        )
    }

    @Test
    fun `should not send the day summary before an hour after the business closes`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T17:59:00Z"))
        fixture.employeeDays(TimeZone.UTC, EmployeeDay.stub())

        whenn()
        fixture.sut()

        then()
        assertTrue(fixture.daySummaries().isEmpty())
        coVerify(exactly = 0) { fixture.reminderDataSource.getEmployeeDays(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.reminderDataSource.claimDaySummary(any(), any(), any()) }
    }

    @Test
    fun `should send the day summary an hour after the business closes that day`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T16:00:00Z"))
        val day = EmployeeDay.stub()
        val closesAtThree = Schedule(
            workingDays = listOf(DayOfWeek.WEDNESDAY),
            workingHours = mapOf(DayOfWeek.WEDNESDAY to listOf(WorkHour(LocalTime(8, 0), LocalTime(15, 0)))),
        )
        fixture.employeeDays(TimeZone.UTC, day, schedule = closesAtThree)

        whenn()
        fixture.sut()

        then()
        assertEquals(listOf(day.employeeUserId), fixture.daySummaries().map { it.employeeUserId })
    }

    @Test
    fun `should send the day summary at 19 on a day the business does not work`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-13T19:00:00Z"))
        val day = EmployeeDay.stub()
        fixture.employeeDays(TimeZone.UTC, day)

        whenn()
        fixture.sut()

        then()
        assertEquals(listOf(LocalDate(2027, 3, 14)), fixture.daySummaries().map { it.date })
    }

    @Test
    fun `should not send the day summary before 19 on a day the business does not work`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-13T18:59:00Z"))
        fixture.employeeDays(TimeZone.UTC, EmployeeDay.stub())

        whenn()
        fixture.sut()

        then()
        assertTrue(fixture.daySummaries().isEmpty())
    }

    @Test
    fun `should read the employee days only of businesses whose summary is due`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T18:30:00Z"))
        val due = BusinessSchedule.stub(timeZone = TimeZone.UTC)
        val notYet = BusinessSchedule.stub(timeZone = TimeZone.of("Europe/Lisbon")).copy(
            schedule = Schedule(
                workingDays = listOf(DayOfWeek.WEDNESDAY),
                workingHours = mapOf(DayOfWeek.WEDNESDAY to listOf(WorkHour(LocalTime(9, 0), LocalTime(20, 0)))),
            ),
        )
        coEvery {
            fixture.reminderDataSource.getBusinessSchedules(LocalDate(2027, 3, 9), fixture.clock.now)
        } returns listOf(due, notYet)

        whenn()
        fixture.sut()

        then()
        coVerify(exactly = 1) { fixture.reminderDataSource.getEmployeeDays(listOf(due.businessId), any(), any()) }
        coVerify(exactly = 1) { fixture.reminderDataSource.getEmployeeDays(any(), any(), any()) }
    }

    @Test
    fun `should count tomorrow and the summary time in the business time zone`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T09:00:00Z"))
        val tokyo = TimeZone.of("Asia/Tokyo")
        val day = EmployeeDay.stub()
        fixture.employeeDays(tokyo, day)

        whenn()
        fixture.sut()

        then()
        coVerify(exactly = 1) {
            fixture.reminderDataSource.getEmployeeDays(
                listOf(day.businessId),
                LocalDate(2027, 3, 11),
                Instant.parse("2027-03-10T15:00:00Z")..<Instant.parse("2027-03-11T15:00:00Z"),
            )
        }
        assertEquals(listOf(LocalDate(2027, 3, 11)), fixture.daySummaries().map { it.date })
        assertEquals(listOf(tokyo), fixture.daySummaries().map { it.timeZone })
        coVerify(exactly = 1) {
            fixture.reminderDataSource.markDaySummarized(
                listOf(day.businessId),
                LocalDate(2027, 3, 11),
                Instant.parse("2027-03-10T15:00:00Z"),
            )
        }
    }

    @Test
    fun `should mark every due business summarized for tomorrow, with or without appointments`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T20:00:00Z"))
        val withAppointments = BusinessSchedule.stub()
        val withoutAppointments = BusinessSchedule.stub()
        coEvery {
            fixture.reminderDataSource.getBusinessSchedules(any(), any())
        } returns listOf(withAppointments, withoutAppointments)
        coEvery {
            fixture.reminderDataSource.getEmployeeDays(any(), any(), any())
        } returns listOf(EmployeeDay.stub(businessId = withAppointments.businessId))

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.reminderDataSource.markDaySummarized(
                listOf(withAppointments.businessId, withoutAppointments.businessId).sorted(),
                LocalDate(2027, 3, 11),
                Instant.parse("2027-03-11T00:00:00Z"),
            )
        }
    }

    @Test
    fun `should not mark a business whose summary is not due yet`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T17:59:00Z"))
        fixture.employeeDays(TimeZone.UTC, EmployeeDay.stub())

        whenn()
        fixture.sut()

        then()
        coVerify(exactly = 0) { fixture.reminderDataSource.markDaySummarized(any(), any(), any()) }
    }

    @Test
    fun `should summarize the due businesses in batches of a hundred, each in its own transaction`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T20:00:00Z"))
        val businesses = List(250) { BusinessSchedule.stub() }
        coEvery { fixture.reminderDataSource.getBusinessSchedules(any(), any()) } returns businesses
        val batches = mutableListOf<List<Uuid>>()
        coEvery { fixture.reminderDataSource.getEmployeeDays(any(), any(), any()) } coAnswers {
            batches += firstArg<Collection<Uuid>>().toList()
            emptyList()
        }

        whenn()
        fixture.sut()

        then()
        assertEquals(businesses.map { it.businessId }.sorted().chunked(100), batches)
        coVerify(exactly = 6) {
            fixture.transactionManager.transaction<Any>(TransactionIsolation.READ_COMMITTED, any())
        }
    }

    @Test
    fun `should still summarize the other batches when one fails and then report the failure`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T20:00:00Z"))
        val businesses = List(150) { BusinessSchedule.stub() }.sortedBy { it.businessId }
        val failing = businesses.first()
        val succeeding = businesses.last()
        val failure = IllegalStateException("database down")
        coEvery { fixture.reminderDataSource.getBusinessSchedules(any(), any()) } returns businesses
        coEvery {
            fixture.reminderDataSource.getEmployeeDays(match { failing.businessId in it }, any(), any())
        } throws failure
        coEvery {
            fixture.reminderDataSource.getEmployeeDays(match { succeeding.businessId in it }, any(), any())
        } returns listOf(EmployeeDay.stub(businessId = succeeding.businessId))

        whenn()
        val result = fixture.sut()

        then()
        assertEquals(failure, result.exceptionOrNull())
        assertEquals(listOf(succeeding.businessId), fixture.daySummaries().map { it.businessId })
        coVerify(exactly = 1) { fixture.reminderDataSource.markDaySummarized(any(), any(), any()) }
    }

    @Test
    fun `should send no day summary when reading the schedules fails and then report the failure`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T20:00:00Z"))
        val failure = IllegalStateException("database down")
        coEvery { fixture.reminderDataSource.getBusinessSchedules(any(), any()) } throws failure

        whenn()
        val result = fixture.sut()

        then()
        assertEquals(failure, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.reminderDataSource.getEmployeeDays(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.reminderDataSource.markDaySummarized(any(), any(), any()) }
    }

    @Test
    fun `should not send a day summary that is already claimed`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T20:00:00Z"))
        fixture.employeeDays(TimeZone.UTC, EmployeeDay.stub())
        coEvery { fixture.reminderDataSource.claimDaySummary(any(), any(), any()) } returns false

        whenn()
        fixture.sut()

        then()
        assertTrue(fixture.daySummaries().isEmpty())
    }

    @Test
    fun `should send every reminder from a read committed transaction`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T20:00:00Z"))
        fixture.clientCandidates(
            ReminderKind.CLIENT_ONE_HOUR,
            ReminderCandidate.stub(from = fixture.clock.now + 1.hours, changedAt = fixture.clock.now - 1.hours),
        )
        fixture.employeeDays(TimeZone.UTC, EmployeeDay.stub())

        whenn()
        fixture.sut()

        then()
        assertEquals(listOf(true, true), fixture.sentInTransaction)
        coVerify(exactly = 4) {
            fixture.transactionManager.transaction<Any>(TransactionIsolation.READ_COMMITTED, any())
        }
    }

    @Test
    fun `should still send the other reminders when one kind fails and then report the failure`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T20:00:00Z"))
        val failure = IllegalStateException("database down")
        coEvery { fixture.reminderDataSource.getEmployeeReminderCandidates(any()) } throws failure
        fixture.clientCandidates(
            ReminderKind.CLIENT_ONE_HOUR,
            ReminderCandidate.stub(from = fixture.clock.now + 1.hours, changedAt = fixture.clock.now - 1.hours),
        )
        fixture.employeeDays(TimeZone.UTC, EmployeeDay.stub())

        whenn()
        val result = fixture.sut()

        then()
        assertEquals(failure, result.exceptionOrNull())
        assertEquals(1, fixture.reminders().size)
        assertEquals(1, fixture.daySummaries().size)
    }

    @Test
    fun `should send a summary to every employee of the business`() = runUnitTest {
        given()
        val fixture = SutFixture(now = Instant.parse("2027-03-10T20:00:00Z"))
        val first = EmployeeDay.stub()
        val second = EmployeeDay.stub(businessId = first.businessId)
        fixture.employeeDays(TimeZone.UTC, first, second)

        whenn()
        fixture.sut()

        then()
        assertEquals(
            setOf(first.employeeUserId, second.employeeUserId),
            fixture
                .daySummaries()
                .map { it.employeeUserId }
                .toSet(),
        )
    }

    @Test
    fun `should send nothing when no business has appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.sentEvents.isEmpty())
        coVerify(exactly = 0) { fixture.reminderDataSource.getEmployeeDays(any(), any(), any()) }
    }

    @Test
    fun `should give every reminder its own idempotency key`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.clientCandidates(
            ReminderKind.CLIENT_ONE_DAY,
            ReminderCandidate.stub(from = fixture.clock.now + 24.hours, changedAt = fixture.clock.now - 1.hours),
            ReminderCandidate.stub(from = fixture.clock.now + 24.hours, changedAt = fixture.clock.now - 1.hours),
        )

        whenn()
        fixture.sut()

        then()
        assertEquals(2, fixture.reminders().map { it.idempotencyKey }.distinct().size)
    }

    @Test
    fun `should claim reminders in appointment id order so concurrent runs lock alike`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val claimed = mutableListOf<Uuid>()
        val candidates = List(5) {
            ReminderCandidate.stub(from = fixture.clock.now + 24.hours, changedAt = fixture.clock.now - 1.hours)
        }
        fixture.clientCandidates(ReminderKind.CLIENT_ONE_DAY, *candidates.toTypedArray())
        coEvery { fixture.reminderDataSource.claimReminder(any(), any(), any()) } coAnswers {
            claimed += firstArg<Uuid>()
            true
        }

        whenn()
        fixture.sut()

        then()
        assertEquals(candidates.map { it.appointmentId }.sorted(), claimed)
    }
}
