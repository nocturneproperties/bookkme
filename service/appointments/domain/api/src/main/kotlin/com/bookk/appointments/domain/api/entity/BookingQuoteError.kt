package com.bookk.appointments.domain.api.entity

import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode

sealed class BookingQuoteError(statusCode: HttpStatusCode, code: Int, message: String) : BusinessError(
    statusCode = statusCode.value,
    code = code,
    message = message,
) {
    class PriceChanged : BookingQuoteError(
        HttpStatusCode.BadRequest,
        AppointmentErrorCodes.PRICE_CHANGED,
        "While booking, price for services has been changed, refresh",
    )

    class DurationChanged : BookingQuoteError(
        HttpStatusCode.BadRequest,
        AppointmentErrorCodes.DURATION_CHANGED,
        "While booking, duration for services has been changed, refresh",
    )

    class ServicesSignatureMiss : BookingQuoteError(
        HttpStatusCode.BadRequest,
        AppointmentErrorCodes.SERVICES_VALIDATION_FAILED,
        "The offer is invalid or does not match the requested services",
    )

    class TokenAlreadyUsed : BookingQuoteError(
        HttpStatusCode.UnprocessableEntity,
        AppointmentErrorCodes.QUOTE_TOKEN_ALREADY_USED,
        "This offer was already used for a booking, get a new offer",
    )

    class OfferExpired : BookingQuoteError(
        HttpStatusCode.UnprocessableEntity,
        AppointmentErrorCodes.OFFER_EXPIRED,
        "The offer expired, get a new offer",
    )
}
