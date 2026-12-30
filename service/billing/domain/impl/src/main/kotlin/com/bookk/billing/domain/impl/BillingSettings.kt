package com.bookk.billing.domain.impl

import com.bookk.billing.domain.api.entity.SubscriptionSource

internal class BillingSettings(connectedSources: Set<SubscriptionSource>) {
    val subscriptionNeeded: Boolean = connectedSources.isNotEmpty()
}
