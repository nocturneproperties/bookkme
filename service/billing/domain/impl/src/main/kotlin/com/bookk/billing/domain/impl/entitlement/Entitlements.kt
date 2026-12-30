package com.bookk.billing.domain.impl.entitlement

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import kotlin.time.Instant

internal class Entitlements(private val subscriptionTiers: SubscriptionTiers) {

    fun of(subscriptions: List<Subscription>, now: Instant): Entitlement {
        val counting = activeLargestFirst(subscriptions, now).firstOrNull() ?: return Entitlement.NONE
        return Entitlement(
            subscriptionNeeded = true,
            benefits = subscriptionTiers.getOrLargest(counting.tierId).benefits,
            until = counting.accessEndsAt(),
        )
    }

    fun activeLargestFirst(subscriptions: List<Subscription>, now: Instant): List<Subscription> {
        val bySizeThenEnd = compareBy<Subscription>(
            { subscriptionTiers.getOrLargest(it.tierId).order },
            { it.accessEndsAt() },
        )
        return subscriptions
            .filter { it.isActiveAt(now) }
            .sortedWith(bySizeThenEnd.reversed())
    }
}
