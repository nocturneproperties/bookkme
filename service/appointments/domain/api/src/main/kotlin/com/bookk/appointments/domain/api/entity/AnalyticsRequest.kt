package com.bookk.appointments.domain.api.entity

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class AnalyticsRequest(
    val employeeId: Uuid,
    val createdAt: Instant,
    val status: AppointmentRequestStatus,
    val resolvedAt: Instant?,
) {
    companion object {
        fun stub(
            employeeId: Uuid = Uuid.random(),
            createdAt: Instant = Instant.fromEpochMilliseconds(0),
            status: AppointmentRequestStatus = AppointmentRequestStatus.PENDING,
            resolvedAt: Instant? = null,
        ): AnalyticsRequest {
            return AnalyticsRequest(
                employeeId = employeeId,
                createdAt = createdAt,
                status = status,
                resolvedAt = resolvedAt,
            )
        }
    }
}
