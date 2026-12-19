package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import library.schedule.WorkHour

@Serializable
data class BookingServerError(
    @ProtoNumber(1) val errorCode: Int,
    @ProtoNumber(2) val message: String,
    @ProtoNumber(3) val conflicts: List<TimeSlot>,
    @ProtoNumber(4) val breakMinutes: Int?,
    @ProtoNumber(5) val workingHours: List<WorkHour>,
) {
    companion object {
        fun stub(
            errorCode: Int = AppointmentErrorCodes.EMPLOYEE_BUSY,
            message: String = "",
            conflicts: List<TimeSlot> = emptyList(),
            breakMinutes: Int? = null,
            workingHours: List<WorkHour> = emptyList(),
        ): BookingServerError {
            return BookingServerError(errorCode, message, conflicts, breakMinutes, workingHours)
        }
    }
}
