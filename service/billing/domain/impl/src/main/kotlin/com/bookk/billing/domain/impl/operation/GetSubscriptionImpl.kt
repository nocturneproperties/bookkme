package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.BillingSettings
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetSubscriptionImpl(
    private val subscriptionDataSource: SubscriptionDataSource,
    private val subscriptionOwnerDataSource: SubscriptionOwnerDataSource,
    private val entitlements: Entitlements,
    private val billingSettings: BillingSettings,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : GetSubscription {

    override suspend fun invoke(userId: Uuid, isDemo: Boolean): Result<SubscriptionOverview> {
        if (isDemo) return Result.failure(GetSubscription.Error.DemoRestricted())
        if (!billingSettings.subscriptionNeeded) return Result.success(NO_SUBSCRIPTION_NEEDED)

        return transactionManager.transaction {
            val purchaseAccountId = subscriptionOwnerDataSource.getOrCreatePurchaseAccountId(userId)
            val subscriptions = subscriptionDataSource.getAll(userId)
            val now = clock.now()
            SubscriptionOverview(
                entitlement = entitlements.of(subscriptions, now),
                subscriptions = activeOrLastEnded(subscriptions, now),
                purchaseAccountId = purchaseAccountId,
            )
        }
    }

    private fun activeOrLastEnded(subscriptions: List<Subscription>, now: Instant): List<Subscription> {
        return entitlements.activeLargestFirst(subscriptions, now).ifEmpty {
            listOfNotNull(subscriptions.maxByOrNull { it.accessEndsAt() }?.asOf(now))
        }
    }

    private companion object {
        val NO_SUBSCRIPTION_NEEDED = SubscriptionOverview(
            entitlement = Entitlement.EVERYTHING,
            subscriptions = emptyList(),
            purchaseAccountId = null,
        )
    }
}
