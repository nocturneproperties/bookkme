package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class ClientAppointmentStats(
    @ProtoNumber(1) val clientId: Uuid,
    @ProtoNumber(2) val appointmentCount: Int,
    @ProtoNumber(3) val noShowCount: Int,
) {
    companion object {
        fun none(clientId: Uuid): ClientAppointmentStats {
            return ClientAppointmentStats(clientId = clientId, appointmentCount = 0, noShowCount = 0)
        }

        fun stub(
            clientId: Uuid = Uuid.random(),
            appointmentCount: Int = 0,
            noShowCount: Int = 0,
        ): ClientAppointmentStats {
            return ClientAppointmentStats(
                clientId = clientId,
                appointmentCount = appointmentCount,
                noShowCount = noShowCount,
            )
        }
    }
}
