package com.bookk.billing.domain.api.operation

import com.bookk.billing.domain.api.error.BillingErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode

interface HandleAppStoreNotification {
    suspend operator fun invoke(signedPayload: String): Result<Unit>

    sealed interface Error {
        class NotificationInvalid :
            BusinessError(
                statusCode = HttpStatusCode.BadRequest.value,
                code = BillingErrorCodes.BILLING_NOTIFICATION_INVALID,
                message = "This is not a notification Apple signed for this app",
            ),
            Error

        class StoreUnavailable :
            BusinessError(
                statusCode = HttpStatusCode.ServiceUnavailable.value,
                code = BillingErrorCodes.BILLING_STORE_UNAVAILABLE,
                message = "The store can't be reached, try again later",
            ),
            Error
    }
}
