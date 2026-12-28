package com.bookk.appointments.domain.api.operation

import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.AppointmentRequestDraft
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface CreateAppointmentRequest {
    suspend operator fun invoke(userId: Uuid, draft: AppointmentRequestDraft, isDemo: Boolean): Result<Unit>

    sealed interface Error {
        class DateInThePastNotAllowed :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.DATE_IN_PAST,
                message = "Request date is in the past",
            ),
            Error

        class PendingRequestsLimitReached :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.PENDING_REQUESTS_LIMIT_REACHED,
                message = "You already have the maximum number of pending requests at this business",
            ),
            Error

        class DemoRestricted :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.APPOINTMENTS_DEMO_RESTRICTED,
                message = "A demo account can't book appointments, upgrade the account first",
            ),
            Error

        class InvalidServiceSelection :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.SERVICE_SELECTION_INVALID,
                message = "Services must be a non-empty list of distinct services with positive counts",
            ),
            Error

        class AppointmentsNotEnabled :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.APPOINTMENTS_NOT_ENABLED,
                message = "This business does not take appointments",
            ),
            Error

        class OnlineBookingPaused :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.ONLINE_BOOKING_PAUSED,
                message = "This business has paused online booking",
            ),
            Error

        class BookingTooFarAhead :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.BOOKING_TOO_FAR_AHEAD,
                message = "This business does not take bookings that far ahead",
            ),
            Error

        class BookingTooSoon :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.BOOKING_TOO_SOON,
                message = "This business needs more notice before an online booking",
            ),
            Error
    }
}
