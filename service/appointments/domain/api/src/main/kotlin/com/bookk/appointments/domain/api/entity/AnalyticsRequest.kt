package com.bookk.appointments.domain.api.entity

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class AnalyticsRequest(
    val employeeId: Uuid,
    val createdAt: Instant,
) {
    companion object {
        fun stub(
            employeeId: Uuid = Uuid.random(),
            createdAt: Instant = Instant.fromEpochMilliseconds(0),
        ): AnalyticsRequest {
            return AnalyticsRequest(employeeId = employeeId, createdAt = createdAt)
        }
    }
}
