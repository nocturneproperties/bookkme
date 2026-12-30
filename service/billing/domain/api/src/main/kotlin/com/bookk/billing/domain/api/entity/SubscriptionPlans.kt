package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class SubscriptionPlans(
    @ProtoNumber(1) val subscriptionNeeded: Boolean,
    @ProtoNumber(2) val tiers: List<SubscriptionTier>,
) {
    companion object {
        fun stub(
            subscriptionNeeded: Boolean = false,
            tiers: List<SubscriptionTier> = listOf(SubscriptionTier.stub()),
        ): SubscriptionPlans {
            return SubscriptionPlans(subscriptionNeeded, tiers)
        }
    }
}
