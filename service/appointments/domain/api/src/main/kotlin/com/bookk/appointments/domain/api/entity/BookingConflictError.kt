package com.bookk.appointments.domain.api.entity

import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.time.Duration

sealed class BookingConflictError(code: Int, message: String) : BusinessError(
    statusCode = HttpStatusCode.UnprocessableEntity.value,
    code = code,
    message = message,
) {
    class EmployeeBusy(
        val conflicts: List<TimeSlot>,
        val gap: Duration,
    ) : BookingConflictError(
        AppointmentErrorCodes.EMPLOYEE_BUSY,
        "The employee already has a booking at this time",
    ) {
        override fun toServerError(): BookingServerError {
            val breakMinutes = gap.inWholeMinutes.toInt()
            return BookingServerError(code, message, conflicts, breakMinutes, workingHours = emptyList())
        }
    }
}
