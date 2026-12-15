package com.bookk.server.appointments.client.api.employee

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class EmployeeUpcomingBookings(
    @ProtoNumber(1) val appointments: Long,
    @ProtoNumber(2) val requests: Long,
) {
    fun isEmpty(): Boolean {
        return appointments == 0L && requests == 0L
    }

    companion object {
        fun stub(appointments: Long = 0, requests: Long = 0): EmployeeUpcomingBookings {
            return EmployeeUpcomingBookings(appointments, requests)
        }
    }
}
