package com.bookk.appointments.domain.impl.entity

import com.bookk.appointments.domain.api.entity.BusinessSchedule
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant

internal class BusinessScheduleTest {

    private val wednesday = LocalDate(2027, 3, 10)

    private fun openOnWednesday(vararg hours: WorkHour, dayOffs: List<DayOffRange> = emptyList()): BusinessSchedule {
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.WEDNESDAY),
            workingHours = mapOf(DayOfWeek.WEDNESDAY to hours.toList()),
            dayOffs = dayOffs,
        )
        return BusinessSchedule.stub(schedule = schedule)
    }

    @Test
    fun `should send the summary an hour after the business closes`() = runUnitTest {
        given()
        val business = openOnWednesday(WorkHour(LocalTime(9, 0), LocalTime(17, 0)))

        whenn()
        val time = business.daySummaryTime(wednesday)

        then()
        assertEquals(LocalTime(18, 0), time)
    }

    @Test
    fun `should send the summary an hour after an extra working day closes`() = runUnitTest {
        given()
        val thursday = LocalDate(2027, 3, 11)
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.WEDNESDAY),
            workingHours = mapOf(DayOfWeek.WEDNESDAY to listOf(WorkHour(LocalTime(9, 0), LocalTime(17, 0)))),
            extraWorkDays = listOf(ExtraWorkDay(thursday, listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0))))),
        )
        val business = BusinessSchedule.stub(schedule = schedule)

        whenn()
        val time = business.daySummaryTime(thursday)

        then()
        assertEquals(LocalTime(15, 0), time)
    }

    @Test
    fun `should count from the end of the last range of the day`() = runUnitTest {
        given()
        val business = openOnWednesday(
            WorkHour(LocalTime(14, 0), LocalTime(20, 30)),
            WorkHour(LocalTime(9, 0), LocalTime(12, 0)),
        )

        whenn()
        val time = business.daySummaryTime(wednesday)

        then()
        assertEquals(LocalTime(21, 30), time)
    }

    @Test
    fun `should send at 19 on a day the business does not work`() = runUnitTest {
        given()
        val business = openOnWednesday(WorkHour(LocalTime(9, 0), LocalTime(17, 0)))

        whenn()
        val time = business.daySummaryTime(LocalDate(2027, 3, 11))

        then()
        assertEquals(LocalTime(19, 0), time)
    }

    @Test
    fun `should send at 19 on a day off`() = runUnitTest {
        given()
        val business = openOnWednesday(
            WorkHour(LocalTime(9, 0), LocalTime(17, 0)),
            dayOffs = listOf(DayOffRange(start = wednesday, end = wednesday)),
        )

        whenn()
        val time = business.daySummaryTime(wednesday)

        then()
        assertEquals(LocalTime(19, 0), time)
    }

    @Test
    fun `should send at 19 on a working day without hours`() = runUnitTest {
        given()
        val business = openOnWednesday(WorkHour(LocalTime(10, 0), LocalTime(10, 0)))

        whenn()
        val time = business.daySummaryTime(wednesday)

        then()
        assertEquals(LocalTime(19, 0), time)
    }

    @Test
    fun `should send no later than 23 when the business closes late`() = runUnitTest {
        given()
        val business = openOnWednesday(WorkHour(LocalTime(12, 0), LocalTime(22, 30)))

        whenn()
        val time = business.daySummaryTime(wednesday)

        then()
        assertEquals(LocalTime(23, 0), time)
    }

    @Test
    fun `should send at 23 when the shift runs past midnight`() = runUnitTest {
        given()
        val business = openOnWednesday(WorkHour(LocalTime(18, 0), LocalTime(2, 0)))

        whenn()
        val time = business.daySummaryTime(wednesday)

        then()
        assertEquals(LocalTime(23, 0), time)
    }

    @Test
    fun `should not be due before the summary time in the business time zone`() = runUnitTest {
        given()
        val business = openOnWednesday(WorkHour(LocalTime(9, 0), LocalTime(17, 0)))
            .copy(timeZone = TimeZone.of("Europe/Kyiv"))

        whenn()
        val due = business.isDaySummaryDue(Instant.parse("2027-03-10T15:59:00Z"))

        then()
        assertFalse(due)
    }

    @Test
    fun `should be due from the summary time in the business time zone`() = runUnitTest {
        given()
        val business = openOnWednesday(WorkHour(LocalTime(9, 0), LocalTime(17, 0)))
            .copy(timeZone = TimeZone.of("Europe/Kyiv"))

        whenn()
        val due = business.isDaySummaryDue(Instant.parse("2027-03-10T16:00:00Z"))

        then()
        assertTrue(due)
    }
}
