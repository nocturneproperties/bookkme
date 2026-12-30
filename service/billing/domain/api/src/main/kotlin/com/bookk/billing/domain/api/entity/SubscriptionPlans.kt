package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class SubscriptionPlans(
    @ProtoNumber(1) val tiers: List<SubscriptionTier>,
) {
    companion object {
        fun stub(tiers: List<SubscriptionTier> = listOf(SubscriptionTier.stub())): SubscriptionPlans {
            return SubscriptionPlans(tiers)
        }
    }
}
