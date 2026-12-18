package com.bookk.appointments.domain.api.entity

import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import library.schedule.WorkHour

sealed class BookingScheduleError(code: Int, message: String) : BusinessError(
    statusCode = HttpStatusCode.UnprocessableEntity.value,
    code = code,
    message = message,
) {
    class BusinessDateNotAllowed : BookingScheduleError(
        AppointmentErrorCodes.BUSINESS_DATE_NOT_ALLOWED,
        "The business does not work on this date",
    )

    class BusinessTimeNotAllowed(val workingHours: List<WorkHour>) :
        BookingScheduleError(
            AppointmentErrorCodes.BUSINESS_TIME_NOT_ALLOWED,
            "This time is outside the business working hours",
        ) {
        override fun toServerError(): BookingServerError {
            return BookingServerError(code, message, conflicts = emptyList(), breakMinutes = null, workingHours)
        }
    }

    class EmployeeDateNotAllowed : BookingScheduleError(
        AppointmentErrorCodes.EMPLOYEE_DATE_NOT_ALLOWED,
        "The employee does not work on this date",
    )

    class EmployeeTimeNotAllowed(val workingHours: List<WorkHour>) :
        BookingScheduleError(
            AppointmentErrorCodes.EMPLOYEE_TIME_NOT_ALLOWED,
            "This time is outside the employee working hours",
        ) {
        override fun toServerError(): BookingServerError {
            return BookingServerError(code, message, conflicts = emptyList(), breakMinutes = null, workingHours)
        }
    }
}
