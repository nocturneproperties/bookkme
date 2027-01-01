package com.bookk.billing.domain.api.operation

import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.error.BillingErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface RecordAppStorePurchase {
    suspend operator fun invoke(userId: Uuid, isDemo: Boolean, signedTransaction: String): Result<SubscriptionOverview>

    sealed interface Error {
        class PurchaseInvalid :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BillingErrorCodes.BILLING_PURCHASE_INVALID,
                message = "This is not a purchase Apple signed for this app",
            ),
            Error

        class ProductUnknown :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BillingErrorCodes.BILLING_PRODUCT_UNKNOWN,
                message = "No subscription plan is sold as this product",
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
