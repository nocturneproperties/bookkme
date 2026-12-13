package com.bookk.appointments.domain.api.entity

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

enum class ReminderKind(val before: Duration, val catchUp: Duration, val clientOffset: ReminderOffset?) {
    CLIENT_ONE_HOUR(ReminderOffset.ONE_HOUR.before, 30.minutes, ReminderOffset.ONE_HOUR),
    CLIENT_TWO_HOURS(ReminderOffset.TWO_HOURS.before, 30.minutes, ReminderOffset.TWO_HOURS),
    CLIENT_ONE_DAY(ReminderOffset.ONE_DAY.before, 30.minutes, ReminderOffset.ONE_DAY),
    CLIENT_TWO_DAYS(ReminderOffset.TWO_DAYS.before, 30.minutes, ReminderOffset.TWO_DAYS),
    EMPLOYEE_BEFORE_APPOINTMENT(15.minutes, 15.minutes, null),
    ;

    fun startsWithin(now: Instant): ClosedRange<Instant> {
        val latestStart = now + before
        return (latestStart - catchUp)..latestStart
    }

    fun isDue(candidate: ReminderCandidate): Boolean {
        return candidate.from - before >= candidate.changedAt
    }

    companion object {
        val client: List<ReminderKind> = entries.filter { it.clientOffset != null }

        fun of(offset: ReminderOffset): ReminderKind {
            return client.single { it.clientOffset == offset }
        }
    }
}
