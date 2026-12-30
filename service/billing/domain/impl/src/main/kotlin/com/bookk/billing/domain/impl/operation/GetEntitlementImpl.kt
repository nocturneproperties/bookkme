package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.operation.GetEntitlement
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.impl.BillingSettings
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class GetEntitlementImpl(
    private val subscriptionDataSource: SubscriptionDataSource,
    private val entitlements: Entitlements,
    private val billingSettings: BillingSettings,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : GetEntitlement {

    override suspend fun invoke(userId: Uuid): Result<Entitlement> {
        if (!billingSettings.subscriptionNeeded) return Result.success(Entitlement.EVERYTHING)

        return transactionManager.transaction {
            entitlements.of(subscriptionDataSource.getAll(userId), clock.now())
        }
    }
}
