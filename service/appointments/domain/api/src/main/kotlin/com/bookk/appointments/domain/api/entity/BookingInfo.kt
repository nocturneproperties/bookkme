package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class BookingInfo(
    @ProtoNumber(1) val businessId: Uuid,
    @ProtoNumber(2) val appointmentNote: String,
    @ProtoNumber(3) val onlineBookingPaused: Boolean = false,
) {
    companion object {
        fun stub(
            businessId: Uuid = Uuid.random(),
            appointmentNote: String = "Note",
            onlineBookingPaused: Boolean = false,
        ): BookingInfo {
            return BookingInfo(
                businessId = businessId,
                appointmentNote = appointmentNote,
                onlineBookingPaused = onlineBookingPaused,
            )
        }
    }
}
