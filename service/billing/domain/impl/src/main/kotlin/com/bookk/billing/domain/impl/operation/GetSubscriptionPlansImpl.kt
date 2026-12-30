package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SubscriptionPlans
import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.domain.impl.BillingSettings
import com.bookk.billing.domain.impl.tier.SubscriptionTiers

internal class GetSubscriptionPlansImpl(
    private val subscriptionTiers: SubscriptionTiers,
    private val billingSettings: BillingSettings,
) : GetSubscriptionPlans {

    override suspend fun invoke(): Result<SubscriptionPlans> {
        return Result.success(
            SubscriptionPlans(
                subscriptionNeeded = billingSettings.subscriptionNeeded,
                tiers = subscriptionTiers.ordered,
            ),
        )
    }
}
