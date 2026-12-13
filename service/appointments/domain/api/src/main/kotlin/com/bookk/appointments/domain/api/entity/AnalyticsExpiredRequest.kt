package com.bookk.appointments.domain.api.entity

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class AnalyticsExpiredRequest(
    val employeeId: Uuid,
    val expiredAt: Instant,
) {
    companion object {
        fun stub(
            employeeId: Uuid = Uuid.random(),
            expiredAt: Instant = Instant.fromEpochMilliseconds(0),
        ): AnalyticsExpiredRequest {
            return AnalyticsExpiredRequest(employeeId = employeeId, expiredAt = expiredAt)
        }
    }
}
