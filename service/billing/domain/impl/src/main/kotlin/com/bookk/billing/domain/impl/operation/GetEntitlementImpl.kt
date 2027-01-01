package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.BillingFeatureFlag
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.operation.GetEntitlement
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.featureflag.FeatureFlagDataSource
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class GetEntitlementImpl(
    private val subscriptionDataSource: SubscriptionDataSource,
    private val entitlements: Entitlements,
    private val featureFlagDataSource: FeatureFlagDataSource,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : GetEntitlement {

    override suspend fun invoke(userId: Uuid): Result<Entitlement> = transactionManager.transaction {
        val isRequired = featureFlagDataSource.isEnabled(BillingFeatureFlag.SUBSCRIPTION_REQUIRED)
        if (!isRequired) return@transaction Entitlement.EVERYTHING

        entitlements.of(subscriptionDataSource.getAll(userId), clock.now())
    }
}
