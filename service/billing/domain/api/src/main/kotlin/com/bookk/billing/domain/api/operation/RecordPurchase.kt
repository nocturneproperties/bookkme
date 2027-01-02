package com.bookk.billing.domain.api.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.error.BillingErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface RecordPurchase {
    suspend operator fun invoke(
        userId: Uuid,
        isDemo: Boolean,
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
    ): Result<Unit>

    sealed interface Error {
        class DemoRestricted :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BillingErrorCodes.BILLING_DEMO_RESTRICTED,
                message = "A demo account can't use a subscription, upgrade the account first",
            ),
            Error

        class PurchaseUsedByAnotherAccount :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BillingErrorCodes.BILLING_PURCHASE_USED_BY_ANOTHER_ACCOUNT,
                message = "This purchase belongs to another BookkMe account",
            ),
            Error

        class PurchaseNotFound :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BillingErrorCodes.BILLING_PURCHASE_NOT_FOUND,
                message = "The store does not know this purchase",
            ),
            Error

        class PurchasePending :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BillingErrorCodes.BILLING_PURCHASE_PENDING,
                message = "The payment for this purchase is still pending",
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
