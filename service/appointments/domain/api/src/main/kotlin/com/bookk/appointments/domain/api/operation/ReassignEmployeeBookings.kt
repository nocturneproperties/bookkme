package com.bookk.appointments.domain.api.operation

import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.EmployeeReassignment
import com.bookk.appointments.domain.api.entity.ReassignmentResult
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface ReassignEmployeeBookings {
    suspend operator fun invoke(
        userId: Uuid,
        businessId: Uuid,
        reassignment: EmployeeReassignment,
    ): Result<ReassignmentResult>

    sealed interface Error {
        class SameEmployee :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.REASSIGN_SAME_EMPLOYEE,
                message = "Bookings can only be moved to another employee",
            ),
            Error

        class EmployeeLeaving :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.EMPLOYEE_LEAVING,
                message = "The employee leaves the business before this time",
            ),
            Error
    }
}
