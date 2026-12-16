package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class BookingConflict(
    @ProtoNumber(1) val request: AppointmentRequest,
    @ProtoNumber(2) val appointments: List<Appointment>,
) {
    companion object {
        fun stub(
            request: AppointmentRequest = AppointmentRequest.stub(),
            appointments: List<Appointment> = listOf(Appointment.stub()),
        ): BookingConflict {
            return BookingConflict(request = request, appointments = appointments)
        }
    }
}
