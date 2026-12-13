package com.bookk.appointments.domain.api.entity

import kotlinx.datetime.TimeZone
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.uuid.Uuid

data class ReminderCandidate(
    val appointmentId: Uuid,
    val businessId: Uuid,
    val recipientUserId: Uuid,
    val from: Instant,
    val to: Instant,
    val changedAt: Instant,
    val timeZone: TimeZone,
    val businessName: String,
    val address: String,
    val serviceNames: List<String>,
) {
    companion object {
        fun stub(
            appointmentId: Uuid = Uuid.random(),
            businessId: Uuid = Uuid.random(),
            recipientUserId: Uuid = Uuid.random(),
            from: Instant = Instant.fromEpochMilliseconds(0),
            to: Instant = from + 1.hours,
            changedAt: Instant = Instant.fromEpochMilliseconds(0),
            timeZone: TimeZone = TimeZone.UTC,
            businessName: String = "Studio",
            address: String = "Main street 1",
            serviceNames: List<String> = emptyList(),
        ): ReminderCandidate {
            return ReminderCandidate(
                appointmentId = appointmentId,
                businessId = businessId,
                recipientUserId = recipientUserId,
                from = from,
                to = to,
                changedAt = changedAt,
                timeZone = timeZone,
                businessName = businessName,
                address = address,
                serviceNames = serviceNames,
            )
        }
    }
}
