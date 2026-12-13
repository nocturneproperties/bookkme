package com.bookk.appointments.domain.api.entity

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

data class AnalyticsAppointment(
    val employeeId: Uuid,
    val start: Instant,
    val end: Instant,
    val status: AppointmentStatus,
    val basePrice: Long,
    val finalPrice: Long,
    val createdAt: Instant,
    val requestedAt: Instant?,
    val resolvedAt: Instant?,
) {
    companion object {
        fun stub(
            employeeId: Uuid = Uuid.random(),
            start: Instant = Instant.fromEpochMilliseconds(0),
            end: Instant = start + 30.minutes,
            status: AppointmentStatus = AppointmentStatus.SCHEDULED,
            basePrice: Long = 1000,
            finalPrice: Long = basePrice,
            createdAt: Instant = start,
            requestedAt: Instant? = null,
            resolvedAt: Instant? = null,
        ): AnalyticsAppointment {
            return AnalyticsAppointment(
                employeeId = employeeId,
                start = start,
                end = end,
                status = status,
                basePrice = basePrice,
                finalPrice = finalPrice,
                createdAt = createdAt,
                requestedAt = requestedAt,
                resolvedAt = resolvedAt,
            )
        }
    }
}
