package com.bookk.billing.domain.api.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.error.BillingErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode

interface RefreshSubscription {
    suspend operator fun invoke(source: SubscriptionSource, sourceId: SourceSubscriptionId): Result<Unit>

    sealed interface Error {
        class StoreUnavailable :
            BusinessError(
                statusCode = HttpStatusCode.ServiceUnavailable.value,
                code = BillingErrorCodes.BILLING_STORE_UNAVAILABLE,
                message = "The store can't be reached, try again later",
            ),
            Error
    }
}
