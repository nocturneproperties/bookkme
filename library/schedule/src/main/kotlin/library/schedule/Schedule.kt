package library.schedule

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant

@Serializable
data class Schedule(
    @ProtoNumber(1) val days: Map<DayOfWeek, DayOfWeekSchedule>,
    @ProtoNumber(2) val dayOffs: List<DayOffRange> = emptyList(),
    @ProtoNumber(3) val extraWorkDays: List<ExtraWorkDay> = emptyList(),
) {

    init {
        require(days.keys.containsAll(DayOfWeek.entries)) { "Schedule must cover all 7 days" }
    }

    constructor() : this(
        days = DayOfWeek.entries.associateWith { DayOfWeekSchedule.default(it) },
    )

    constructor(
        workingDays: List<DayOfWeek>,
        workingHours: Map<DayOfWeek, List<WorkHour>>,
        dayOffs: List<DayOffRange> = emptyList(),
        extraWorkDays: List<ExtraWorkDay> = emptyList(),
    ) : this(
        days = DayOfWeek.entries.associateWith { day ->
            DayOfWeekSchedule(
                workingTime = workingHours[day].orEmpty(),
                isActive = workingDays.contains(day),
            )
        },
        dayOffs = dayOffs,
        extraWorkDays = extraWorkDays,
    )

    operator fun get(dayOfWeek: DayOfWeek): DayOfWeekSchedule = days.getValue(dayOfWeek)

    fun activeDays(): List<DayOfWeek> = days.filterValues { it.isActive }.keys.toList()

    fun workingHours(): Map<DayOfWeek, List<WorkHour>> = days.mapValues { it.value.workingTime }

    fun hasEmptyWorkHour(): Boolean {
        val weeklyHours = days.values.flatMap { it.workingTime }
        val extraHours = extraWorkDays.flatMap { it.workingTime }
        return (weeklyHours + extraHours).any { it.isEmpty }
    }

    fun hasExtraWorkDayWithoutHours(): Boolean {
        return extraWorkDays.any { it.workingTime.isEmpty() }
    }

    fun hasDuplicateExtraWorkDay(): Boolean {
        return extraWorkDays.distinctBy { it.date }.size < extraWorkDays.size
    }

    fun hasTooManyExtraWorkDays(): Boolean {
        return extraWorkDays.size > MAX_EXTRA_WORK_DAYS
    }

    fun extraWorkDatesBefore(date: LocalDate): List<LocalDate> {
        return extraWorkDays.map { it.date }.filter { it < date }
    }

    fun workingWeek(): Schedule {
        return copy(dayOffs = emptyList(), extraWorkDays = emptyList())
    }

    fun sameAs(other: Schedule): Boolean {
        return normalized() == other.normalized()
    }

    private fun normalized(): Schedule {
        val sortedDays = days.mapValues { (_, day) -> day.copy(workingTime = day.workingTime.sortedBy { it.from }) }
        val sortedDayOffs = dayOffs.sortedWith(compareBy({ it.start }, { it.end }))
        val sortedExtraWorkDays = extraWorkDays
            .map { day -> day.copy(workingTime = day.workingTime.sortedBy { it.from }) }
            .sortedBy { it.date }
        return Schedule(days = sortedDays, dayOffs = sortedDayOffs, extraWorkDays = sortedExtraWorkDays)
    }

    fun isWorkday(date: LocalDate): Boolean {
        if (extraWorkDayOn(date) != null) return true
        if (!get(date.dayOfWeek).isActive) return false
        return dayOffs.none { date in it.start..it.end }
    }

    fun workingTimeOn(date: LocalDate): List<WorkHour> {
        if (!isWorkday(date)) return emptyList()
        return extraWorkDayOn(date)?.workingTime ?: get(date.dayOfWeek).workingTime
    }

    private fun extraWorkDayOn(date: LocalDate): ExtraWorkDay? {
        return extraWorkDays.firstOrNull { it.date == date }
    }

    fun covers(start: Instant, end: Instant, timeZone: TimeZone): Boolean {
        var coveredUntil = start
        for (slot in workingSlots(start, end, timeZone)) {
            if (slot.start > coveredUntil) return false
            if (slot.endInclusive >= end) return true
            coveredUntil = maxOf(coveredUntil, slot.endInclusive)
        }
        return false
    }

    fun isWorkingAt(instant: Instant, timeZone: TimeZone): Boolean {
        return workingSlots(instant, instant, timeZone).any { instant >= it.start && instant < it.endInclusive }
    }

    private fun workingSlots(start: Instant, end: Instant, timeZone: TimeZone): List<ClosedRange<Instant>> {
        val firstDate = start.toLocalDateTime(timeZone).date.minus(1, DateTimeUnit.DAY)
        val lastDate = end.toLocalDateTime(timeZone).date
        return generateSequence(firstDate) { it.plus(1, DateTimeUnit.DAY) }
            .takeWhile { it <= lastDate }
            .flatMap { date -> workingTimeOn(date).map { it.slotOn(date, timeZone) } }
            .sortedBy { it.start }
            .toList()
    }

    companion object {
        const val MAX_EXTRA_WORK_DAYS = 30

        fun empty(): Schedule = Schedule(workingDays = emptyList(), workingHours = emptyMap())
    }
}
