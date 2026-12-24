package library.schedule

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant

internal class ExtraWorkDayScheduleTest {

    private val timeZone = TimeZone.of("Europe/Warsaw")
    private val friday = LocalDate(2026, 12, 18)
    private val sunday = LocalDate(2026, 12, 20)
    private val nextSunday = LocalDate(2026, 12, 27)
    private val morning = WorkHour(LocalTime(10, 0), LocalTime(14, 0))

    private fun at(date: LocalDate, hour: Int): Instant {
        return date.atTime(hour, 0).toInstant(timeZone)
    }

    private fun weekdays(
        extraWorkDays: List<ExtraWorkDay> = emptyList(),
        dayOffs: List<DayOffRange> = emptyList(),
    ): Schedule {
        val weekdays = DayOfWeek.entries.filter { it < DayOfWeek.SATURDAY }
        return Schedule(
            workingDays = weekdays,
            workingHours = weekdays.associateWith { listOf(WorkHour.NINE_TO_FIVE) },
            dayOffs = dayOffs,
            extraWorkDays = extraWorkDays,
        )
    }

    @Test
    fun `should make a closed weekday a workday on the extra working day date`() = runUnitTest {
        given()
        val schedule = weekdays(extraWorkDays = listOf(ExtraWorkDay(sunday, listOf(morning))))

        whenn()
        val isWorkday = schedule.isWorkday(sunday)

        then()
        assertTrue(isWorkday)
        assertFalse(schedule.isWorkday(nextSunday))
    }

    @Test
    fun `should cover a range inside the extra working day hours on a closed weekday`() = runUnitTest {
        given()
        val schedule = weekdays(extraWorkDays = listOf(ExtraWorkDay(sunday, listOf(morning))))

        whenn()
        val covered = schedule.covers(at(sunday, 10), at(sunday, 12), timeZone)

        then()
        assertTrue(covered)
        assertFalse(schedule.covers(at(sunday, 13), at(sunday, 15), timeZone))
        assertFalse(schedule.covers(at(nextSunday, 10), at(nextSunday, 12), timeZone))
    }

    @Test
    fun `should replace the weekday hours with the extra working day hours on an open weekday`() = runUnitTest {
        given()
        val schedule = weekdays(extraWorkDays = listOf(ExtraWorkDay(friday, listOf(morning))))

        whenn()
        val coveredAfternoon = schedule.covers(at(friday, 15), at(friday, 16), timeZone)

        then()
        assertFalse(coveredAfternoon)
        assertTrue(schedule.covers(at(friday, 10), at(friday, 11), timeZone))
        assertEquals(listOf(morning), schedule.workingTimeOn(friday))
    }

    @Test
    fun `should open an extra working day inside a day off range`() = runUnitTest {
        given()
        val holidays = DayOffRange(start = LocalDate(2026, 12, 24), end = LocalDate(2027, 1, 2))
        val workingMonday = LocalDate(2026, 12, 28)
        val schedule = weekdays(
            extraWorkDays = listOf(ExtraWorkDay(workingMonday, listOf(morning))),
            dayOffs = listOf(holidays),
        )

        whenn()
        val isWorkday = schedule.isWorkday(workingMonday)

        then()
        assertTrue(isWorkday)
        assertTrue(schedule.covers(at(workingMonday, 10), at(workingMonday, 12), timeZone))
        assertFalse(schedule.isWorkday(LocalDate(2026, 12, 29)))
    }

    @Test
    fun `should be working at an instant inside the extra working day hours`() = runUnitTest {
        given()
        val schedule = weekdays(extraWorkDays = listOf(ExtraWorkDay(sunday, listOf(morning))))

        whenn()
        val working = schedule.isWorkingAt(at(sunday, 11), timeZone)

        then()
        assertTrue(working)
        assertFalse(schedule.isWorkingAt(at(sunday, 14), timeZone))
    }

    @Test
    fun `should give no working time on a day off and the weekday hours on a plain workday`() = runUnitTest {
        given()
        val schedule = weekdays(dayOffs = listOf(DayOffRange(friday, friday)))

        whenn()
        val dayOffTime = schedule.workingTimeOn(friday)

        then()
        assertEquals(emptyList<WorkHour>(), dayOffTime)
        assertEquals(listOf(WorkHour.NINE_TO_FIVE), schedule.workingTimeOn(LocalDate(2026, 12, 17)))
        assertEquals(emptyList<WorkHour>(), schedule.workingTimeOn(sunday))
    }

    @Test
    fun `should report an empty work hour range on an extra working day`() = runUnitTest {
        given()
        val empty = WorkHour(LocalTime(10, 0), LocalTime(10, 0))
        val schedule = weekdays(extraWorkDays = listOf(ExtraWorkDay(sunday, listOf(empty))))

        whenn()
        val hasEmpty = schedule.hasEmptyWorkHour()

        then()
        assertTrue(hasEmpty)
    }

    @Test
    fun `should report an extra working day without work hours`() = runUnitTest {
        given()
        val schedule = weekdays(extraWorkDays = listOf(ExtraWorkDay(sunday, emptyList())))

        whenn()
        val withoutHours = schedule.hasExtraWorkDayWithoutHours()

        then()
        assertTrue(withoutHours)
        assertFalse(
            weekdays(extraWorkDays = listOf(ExtraWorkDay(sunday, listOf(morning)))).hasExtraWorkDayWithoutHours(),
        )
    }

    @Test
    fun `should report two extra working days on one date`() = runUnitTest {
        given()
        val schedule = weekdays(
            extraWorkDays = listOf(ExtraWorkDay(sunday, listOf(morning)), ExtraWorkDay(sunday, listOf(morning))),
        )

        whenn()
        val hasDuplicate = schedule.hasDuplicateExtraWorkDay()

        then()
        assertTrue(hasDuplicate)
        assertFalse(weekdays(extraWorkDays = listOf(ExtraWorkDay(sunday, listOf(morning)))).hasDuplicateExtraWorkDay())
    }

    @Test
    fun `should allow at most the maximum number of extra working days`() = runUnitTest {
        given()
        val dates = generateSequence(sunday) { it.plus(1, DateTimeUnit.DAY) }
        val allowed = dates
            .take(Schedule.MAX_EXTRA_WORK_DAYS)
            .map { ExtraWorkDay(it, listOf(morning)) }
            .toList()
        val oneMore = dates
            .take(Schedule.MAX_EXTRA_WORK_DAYS + 1)
            .map { ExtraWorkDay(it, listOf(morning)) }
            .toList()

        whenn()
        val tooMany = weekdays(extraWorkDays = oneMore).hasTooManyExtraWorkDays()

        then()
        assertTrue(tooMany)
        assertFalse(weekdays(extraWorkDays = allowed).hasTooManyExtraWorkDays())
    }

    @Test
    fun `should give the extra working dates before a date`() = runUnitTest {
        given()
        val schedule = weekdays(
            extraWorkDays = listOf(ExtraWorkDay(nextSunday, listOf(morning)), ExtraWorkDay(sunday, listOf(morning))),
        )

        whenn()
        val dates = schedule.extraWorkDatesBefore(nextSunday)

        then()
        assertEquals(listOf(sunday), dates)
    }

    @Test
    fun `should drop extra working days from the working week`() = runUnitTest {
        given()
        val schedule = weekdays(extraWorkDays = listOf(ExtraWorkDay(sunday, listOf(morning))))

        whenn()
        val workingWeek = schedule.workingWeek()

        then()
        assertEquals(emptyList<ExtraWorkDay>(), workingWeek.extraWorkDays)
        assertFalse(workingWeek.isWorkday(sunday))
    }

    @Test
    fun `should treat schedules with extra working days in another order as the same`() = runUnitTest {
        given()
        val sundayExtra = ExtraWorkDay(sunday, listOf(morning))
        val nextSundayExtra = ExtraWorkDay(nextSunday, listOf(morning))
        val schedule = weekdays(extraWorkDays = listOf(sundayExtra, nextSundayExtra))

        whenn()
        val same = schedule.sameAs(weekdays(extraWorkDays = listOf(nextSundayExtra, sundayExtra)))

        then()
        assertTrue(same)
        assertFalse(schedule.sameAs(weekdays(extraWorkDays = listOf(sundayExtra))))
    }

    @Test
    fun `should decode a schedule sent without extra working days`() = runUnitTest {
        given()
        val legacy = LegacySchedule(days = Schedule().days, dayOffs = listOf(DayOffRange(friday, friday)))
        val bytes = ProtoBuf.encodeToByteArray(LegacySchedule.serializer(), legacy)

        whenn()
        val schedule = ProtoBuf.decodeFromByteArray(Schedule.serializer(), bytes)

        then()
        assertEquals(emptyList<ExtraWorkDay>(), schedule.extraWorkDays)
        assertEquals(legacy.dayOffs, schedule.dayOffs)
    }

    @Test
    fun `should keep extra working days through the wire`() = runUnitTest {
        given()
        val schedule = weekdays(extraWorkDays = listOf(ExtraWorkDay(sunday, listOf(morning))))

        whenn()
        val bytes = ProtoBuf.encodeToByteArray(Schedule.serializer(), schedule)

        then()
        assertEquals(schedule, ProtoBuf.decodeFromByteArray(Schedule.serializer(), bytes))
    }

    @Serializable
    private class LegacySchedule(
        @ProtoNumber(1) val days: Map<DayOfWeek, DayOfWeekSchedule>,
        @ProtoNumber(2) val dayOffs: List<DayOffRange>,
    )
}
