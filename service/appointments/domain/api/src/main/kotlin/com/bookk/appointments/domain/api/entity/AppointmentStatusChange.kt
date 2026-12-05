package com.bookk.appointments.domain.api.entity

import kotlin.uuid.Uuid

data class AppointmentStatusChange(
    val businessId: Uuid,
    val clientId: Uuid,
    val from: AppointmentStatus?,
    val to: AppointmentStatus?,
) {
    val isNewAppointment: Boolean
        get() {
            return from == null
        }

    companion object {
        fun created(appointment: Appointment): AppointmentStatusChange {
            return AppointmentStatusChange(appointment.businessId, appointment.client.id, null, appointment.status)
        }

        fun between(before: Appointment, after: Appointment): AppointmentStatusChange {
            return AppointmentStatusChange(before.businessId, before.client.id, before.status, after.status)
        }

        fun stub(
            businessId: Uuid = Uuid.random(),
            clientId: Uuid = Uuid.random(),
            from: AppointmentStatus? = AppointmentStatus.SCHEDULED,
            to: AppointmentStatus? = AppointmentStatus.CANCELLED,
        ): AppointmentStatusChange {
            return AppointmentStatusChange(businessId, clientId, from, to)
        }
    }
}
