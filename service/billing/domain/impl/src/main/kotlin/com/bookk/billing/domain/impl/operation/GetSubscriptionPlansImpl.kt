package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SubscriptionPlans
import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.domain.impl.tier.SubscriptionTiers

internal class GetSubscriptionPlansImpl(private val subscriptionTiers: SubscriptionTiers) : GetSubscriptionPlans {

    override suspend fun invoke(): Result<SubscriptionPlans> {
        return Result.success(SubscriptionPlans(subscriptionTiers.smallestFirst()))
    }
}
