package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.BillingFeatureFlag
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import library.featureflag.FeatureFlagDataSource
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetSubscriptionImpl(
    private val subscriptionDataSource: SubscriptionDataSource,
    private val subscriptionOwnerDataSource: SubscriptionOwnerDataSource,
    private val deletedUserDataSource: DeletedUserDataSource,
    private val entitlements: Entitlements,
    private val featureFlagDataSource: FeatureFlagDataSource,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : GetSubscription {

    override suspend fun invoke(userId: Uuid, isDemo: Boolean): Result<SubscriptionOverview> {
        if (isDemo) return Result.failure(GetSubscription.Error.DemoRestricted())

        return transactionManager.transaction {
            if (deletedUserDataSource.isDeletedForShare(userId)) throw Error.OperationNotAllowed()

            val purchaseAccountId = subscriptionOwnerDataSource.getOrCreatePurchaseAccountId(userId)
            val subscriptions = subscriptionDataSource.getAll(userId)
            val now = clock.now()
            SubscriptionOverview(
                entitlement = entitlementOf(subscriptions, now),
                subscriptions = activeOrLastEnded(subscriptions, now),
                purchaseAccountId = purchaseAccountId,
            )
        }
    }

    private suspend fun entitlementOf(subscriptions: List<Subscription>, now: Instant): Entitlement {
        val isRequired = featureFlagDataSource.isEnabled(BillingFeatureFlag.SUBSCRIPTION_REQUIRED)
        return if (isRequired) {
            entitlements.of(subscriptions, now)
        } else {
            Entitlement.EVERYTHING
        }
    }

    private fun activeOrLastEnded(subscriptions: List<Subscription>, now: Instant): List<Subscription> {
        return entitlements.activeLargestFirst(subscriptions, now).ifEmpty {
            listOfNotNull(subscriptions.maxByOrNull { it.accessEndsAt() }?.asOf(now))
        }
    }
}
