package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class BookingByReference(
    @ProtoNumber(1) val appointments: List<Appointment>,
    @ProtoNumber(2) val requests: List<AppointmentRequest>,
) {
    fun isEmpty(): Boolean {
        return appointments.isEmpty() && requests.isEmpty()
    }

    companion object {
        fun of(appointment: Appointment?, request: AppointmentRequest?): BookingByReference {
            return BookingByReference(appointments = listOfNotNull(appointment), requests = listOfNotNull(request))
        }

        fun stub(
            appointments: List<Appointment> = listOf(Appointment.stub()),
            requests: List<AppointmentRequest> = emptyList(),
        ): BookingByReference {
            return BookingByReference(appointments = appointments, requests = requests)
        }
    }
}
