package com.bookk.appointments.domain.api.entity

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import library.schedule.Schedule
import kotlin.time.Instant
import kotlin.uuid.Uuid

data class BusinessSchedule(
    val businessId: Uuid,
    val timeZone: TimeZone,
    val schedule: Schedule,
) {
    fun daySummaryTime(date: LocalDate): LocalTime {
        if (!schedule.isWorkday(date)) return SUMMARY_WITHOUT_SHIFT
        val shift = schedule[date.dayOfWeek].workingTime.filterNot { it.isEmpty }
        if (shift.isEmpty()) return SUMMARY_WITHOUT_SHIFT
        if (shift.any { it.endsNextDay }) return LATEST_SUMMARY
        val closing = shift.maxOf { it.to }
        if (closing.hour + HOURS_AFTER_CLOSING >= LATEST_SUMMARY.hour) return LATEST_SUMMARY
        return LocalTime(closing.hour + HOURS_AFTER_CLOSING, closing.minute)
    }

    fun isDaySummaryDue(now: Instant): Boolean {
        val localNow = now.toLocalDateTime(timeZone)
        return localNow.time >= daySummaryTime(localNow.date)
    }

    companion object {
        val SUMMARY_WITHOUT_SHIFT = LocalTime(19, 0)
        val LATEST_SUMMARY = LocalTime(23, 0)
        private const val HOURS_AFTER_CLOSING = 1

        fun stub(
            businessId: Uuid = Uuid.random(),
            timeZone: TimeZone = TimeZone.UTC,
            schedule: Schedule = Schedule(),
        ): BusinessSchedule {
            return BusinessSchedule(businessId, timeZone, schedule)
        }
    }
}
