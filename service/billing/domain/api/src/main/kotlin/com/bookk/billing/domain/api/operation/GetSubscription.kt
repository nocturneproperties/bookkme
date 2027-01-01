package com.bookk.billing.domain.api.operation

import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.error.BillingErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface GetSubscription {
    suspend operator fun invoke(userId: Uuid, isDemo: Boolean): Result<SubscriptionOverview>

    sealed interface Error {
        class DemoRestricted :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BillingErrorCodes.BILLING_DEMO_RESTRICTED,
                message = "A demo account can't use a subscription, upgrade the account first",
            ),
            Error
    }
}
