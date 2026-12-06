package com.bookk.appointments.domain.api.entity

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class EmployeeDay(
    val employeeUserId: Uuid,
    val businessId: Uuid,
    val businessName: String,
    val appointmentCount: Int,
    val firstStart: Instant,
) {
    companion object {
        fun stub(
            employeeUserId: Uuid = Uuid.random(),
            businessId: Uuid = Uuid.random(),
            businessName: String = "Studio",
            appointmentCount: Int = 1,
            firstStart: Instant = Instant.fromEpochMilliseconds(0),
        ): EmployeeDay {
            return EmployeeDay(employeeUserId, businessId, businessName, appointmentCount, firstStart)
        }
    }
}
