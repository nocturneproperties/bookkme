package com.bookk.appointments.domain.api.entity

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant

internal class BookingWindowTest {

    private val kyiv = TimeZone.of("Europe/Kyiv")

    private fun settings(maxBookingDaysAhead: Int, timeZone: TimeZone = TimeZone.UTC): AppointmentSettings {
        return AppointmentSettings.stub(maxBookingDaysAhead = maxBookingDaysAhead).copy(timeZone = timeZone)
    }

    @Test
    fun `should accept any time on the last bookable date`() = runUnitTest {
        given()
        val now = Instant.parse("2027-03-01T10:00:00Z")
        val settings = settings(maxBookingDaysAhead = 2)

        whenn()
        val accepted = settings.isWithinBookingWindow(Instant.parse("2027-03-03T23:45:00Z"), now)

        then()
        assertTrue(accepted)
    }

    @Test
    fun `should refuse a start on the day after the last bookable date`() = runUnitTest {
        given()
        val now = Instant.parse("2027-03-01T10:00:00Z")
        val settings = settings(maxBookingDaysAhead = 2)

        whenn()
        val accepted = settings.isWithinBookingWindow(Instant.parse("2027-03-04T00:00:00Z"), now)

        then()
        assertFalse(accepted)
    }

    @Test
    fun `should count today from the business time zone after midnight there`() = runUnitTest {
        given()
        val now = Instant.parse("2027-03-01T22:30:00Z")
        val settings = settings(maxBookingDaysAhead = 1, timeZone = kyiv)

        whenn()
        val accepted = settings.isWithinBookingWindow(LocalDate(2027, 3, 3), now)

        then()
        assertTrue(accepted)
    }

    @Test
    fun `should count today from the business time zone before midnight there`() = runUnitTest {
        given()
        val now = Instant.parse("2027-03-01T21:30:00Z")
        val settings = settings(maxBookingDaysAhead = 1, timeZone = kyiv)

        whenn()
        val accepted = settings.isWithinBookingWindow(LocalDate(2027, 3, 3), now)

        then()
        assertFalse(accepted)
    }

    @Test
    fun `should read the start's date in the business time zone`() = runUnitTest {
        given()
        val now = Instant.parse("2027-03-01T10:00:00Z")
        val settings = settings(maxBookingDaysAhead = 1, timeZone = kyiv)

        whenn()
        val accepted = settings.isWithinBookingWindow(Instant.parse("2027-03-02T22:30:00Z"), now)

        then()
        assertFalse(accepted)
    }

    @Test
    fun `should let clients book two years ahead and no further by default`() = runUnitTest {
        given()
        val now = Instant.parse("2027-03-01T10:00:00Z")
        val settings = AppointmentSettings.stub()

        whenn()
        val lastDate = settings.isWithinBookingWindow(LocalDate(2029, 2, 28), now)
        val dayAfter = settings.isWithinBookingWindow(LocalDate(2029, 3, 1), now)

        then()
        assertTrue(lastDate)
        assertFalse(dayAfter)
    }

    @Test
    fun `should accept a limit from one day to two years in an update`() = runUnitTest {
        given()
        val values = listOf(1, AppointmentSettings.MAX_BOOKING_DAYS_AHEAD, null)

        whenn()
        val valid = values.map { AppointmentSettingsUpdate.stub(maxBookingDaysAhead = it).isMaxBookingDaysAheadValid() }

        then()
        assertTrue(valid.all { it })
    }

    @Test
    fun `should refuse a limit of zero days, a negative one or one over two years in an update`() = runUnitTest {
        given()
        val values = listOf(0, -1, AppointmentSettings.MAX_BOOKING_DAYS_AHEAD + 1)

        whenn()
        val valid = values.map { AppointmentSettingsUpdate.stub(maxBookingDaysAhead = it).isMaxBookingDaysAheadValid() }

        then()
        assertTrue(valid.none { it })
    }
}
