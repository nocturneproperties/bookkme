package com.bookk.billing.domain.impl.tier

import com.bookk.billing.domain.api.entity.SubscriptionPeriod

internal data class SubscriptionProduct(
    val tierId: String,
    val period: SubscriptionPeriod,
)
