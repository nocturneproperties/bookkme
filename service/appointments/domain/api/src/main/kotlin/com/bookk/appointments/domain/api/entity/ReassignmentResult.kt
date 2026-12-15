package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class ReassignmentResult(
    @ProtoNumber(1) val movedAppointments: Int,
    @ProtoNumber(2) val movedRequests: Int,
    @ProtoNumber(3) val notMovedAppointments: List<NotMovedBooking>,
    @ProtoNumber(4) val notMovedRequests: List<NotMovedBooking>,
) {
    @Serializable
    data class NotMovedBooking(
        @ProtoNumber(1) val id: Uuid,
        @ProtoNumber(2) val errorCode: Int,
    ) {
        companion object {
            fun stub(
                id: Uuid = Uuid.random(),
                errorCode: Int = AppointmentErrorCodes.EMPLOYEE_BUSY,
            ): NotMovedBooking {
                return NotMovedBooking(id = id, errorCode = errorCode)
            }
        }
    }

    companion object {
        fun stub(
            movedAppointments: Int = 0,
            movedRequests: Int = 0,
            notMovedAppointments: List<NotMovedBooking> = emptyList(),
            notMovedRequests: List<NotMovedBooking> = emptyList(),
        ): ReassignmentResult {
            return ReassignmentResult(
                movedAppointments = movedAppointments,
                movedRequests = movedRequests,
                notMovedAppointments = notMovedAppointments,
                notMovedRequests = notMovedRequests,
            )
        }
    }
}
