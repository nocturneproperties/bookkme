package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BookingConflictError
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.entity.TimeSlot
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import library.schedule.Schedule
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class EmployeeTimetableTest {

    private class SutFixture(bookings: List<BookedRange> = emptyList()) {
        val nine = Instant.parse("2030-06-03T09:00:00Z")
        val employeeSchedule = Schedule()
        val settings = mockk<AppointmentSettings> {
            every { bookingGap() } returns 10.minutes
            every { requireBookable(any(), any(), employeeSchedule) } just Runs
        }
        val sut = EmployeeTimetable(settings, employeeSchedule, bookings)
    }

    @Test
    fun `should fit a booking inside the schedule with nothing else around it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val booking = Appointment.stub(date = fixture.nine)

        whenn()
        val error = runCatching { fixture.sut.requireFits(booking) }.exceptionOrNull()

        then()
        assertNull(error)
    }

    @Test
    fun `should not fit a booking outside the schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val booking = Appointment.stub(date = fixture.nine)
        every {
            fixture.settings.requireBookable(booking.date, booking.dateEnd, fixture.employeeSchedule)
        } throws BookingScheduleError.EmployeeTimeNotAllowed(emptyList())

        whenn()
        val error = runCatching { fixture.sut.requireFits(booking) }.exceptionOrNull()

        then()
        assertTrue(error is BookingScheduleError.EmployeeTimeNotAllowed)
    }

    @Test
    fun `should not fit a booking within the break of an existing one`() = runUnitTest {
        given()
        val nine = Instant.parse("2030-06-03T09:00:00Z")
        val other = BookedRange.stub(start = nine - 30.minutes, end = nine - 5.minutes)
        val fixture = SutFixture(listOf(other))
        val booking = Appointment.stub(date = nine)

        whenn()
        val error = runCatching { fixture.sut.requireFits(booking) }.exceptionOrNull()

        then()
        val busy = error as BookingConflictError.EmployeeBusy
        assertEquals(listOf(TimeSlot(other.start, other.end)), busy.conflicts)
        assertEquals(10.minutes, busy.gap)
    }

    @Test
    fun `should not count the booking itself as a conflict`() = runUnitTest {
        given()
        val nine = Instant.parse("2030-06-03T09:00:00Z")
        val booking = Appointment.stub(date = nine)
        val fixture = SutFixture(listOf(BookedRange.stub(id = booking.id, start = nine, end = booking.dateEnd)))

        whenn()
        val error = runCatching { fixture.sut.requireFits(booking) }.exceptionOrNull()

        then()
        assertNull(error)
    }

    @Test
    fun `should not fit a booking overlapping one added before it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val first = Appointment.stub(date = fixture.nine)
        val second = Appointment.stub(date = fixture.nine)
        fixture.sut.add(first)

        whenn()
        val error = runCatching { fixture.sut.requireFits(second) }.exceptionOrNull()

        then()
        assertTrue(error is BookingConflictError.EmployeeBusy)
    }
}
