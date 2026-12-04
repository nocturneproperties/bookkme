package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class AppointmentsOnboardingCounts(
    @ProtoNumber(1) val appointmentsEnabled: Long,
    @ProtoNumber(2) val bookingRequested: Long,
    @ProtoNumber(3) val withAppointment: Long,
) {
    companion object {
        fun stub(
            appointmentsEnabled: Long = 0,
            bookingRequested: Long = 0,
            withAppointment: Long = 0,
        ): AppointmentsOnboardingCounts {
            return AppointmentsOnboardingCounts(
                appointmentsEnabled = appointmentsEnabled,
                bookingRequested = bookingRequested,
                withAppointment = withAppointment,
            )
        }
    }
}
