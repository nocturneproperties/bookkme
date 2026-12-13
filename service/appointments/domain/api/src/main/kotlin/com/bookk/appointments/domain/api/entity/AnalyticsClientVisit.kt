package com.bookk.appointments.domain.api.entity

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class AnalyticsClientVisit(
    val clientId: Uuid,
    val employeeId: Uuid,
    val start: Instant,
    val status: AppointmentStatus,
    val finalPrice: Long,
    val hasAccount: Boolean,
) {
    companion object {
        fun stub(
            clientId: Uuid = Uuid.random(),
            employeeId: Uuid = Uuid.random(),
            start: Instant = Instant.fromEpochMilliseconds(0),
            status: AppointmentStatus = AppointmentStatus.COMPLETED,
            finalPrice: Long = 1000,
            hasAccount: Boolean = false,
        ): AnalyticsClientVisit {
            return AnalyticsClientVisit(
                clientId = clientId,
                employeeId = employeeId,
                start = start,
                status = status,
                finalPrice = finalPrice,
                hasAccount = hasAccount,
            )
        }
    }
}
