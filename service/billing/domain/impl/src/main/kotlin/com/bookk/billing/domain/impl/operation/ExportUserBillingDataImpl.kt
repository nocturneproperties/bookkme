package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.billing.client.api.export.BillingUserDataExport
import com.bookk.server.billing.client.api.export.BillingUserDataExport.SubscriptionExport
import com.bookk.server.billing.client.api.export.ExportUserBillingData
import kotlin.uuid.Uuid

internal class ExportUserBillingDataImpl(
    private val subscriptionDataSource: SubscriptionDataSource,
    private val subscriptionOwnerDataSource: SubscriptionOwnerDataSource,
    private val transactionManager: TransactionManager,
) : ExportUserBillingData {

    override suspend fun invoke(userId: Uuid): Result<BillingUserDataExport> = transactionManager.transaction {
        BillingUserDataExport(
            purchaseAccountId = subscriptionOwnerDataSource.findPurchaseAccountId(userId),
            subscriptions = subscriptionDataSource.getAll(userId).map { it.toExport() },
        )
    }

    private fun Subscription.toExport(): SubscriptionExport {
        return SubscriptionExport(
            store = source.name,
            tier = tierId,
            period = period.name,
            status = status.name,
            trial = trial,
            renews = renews,
            periodEndsAt = periodEndsAt,
            graceEndsAt = graceEndsAt,
            endedAt = endedAt,
        )
    }
}
