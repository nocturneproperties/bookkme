package com.bookk.billing.domain.impl.recording

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.impl.store.SubscriptionStores
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import org.slf4j.LoggerFactory

private val purchaseAcknowledgerLogger = LoggerFactory.getLogger(PurchaseAcknowledger::class.java)

internal class PurchaseAcknowledger(
    private val subscriptionStores: SubscriptionStores,
    private val subscriptionDataSource: SubscriptionDataSource,
    private val transactionManager: TransactionManager,
) {
    suspend fun acknowledge(
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
        recorded: StoreSubscription,
    ): Result<Unit> {
        if (!recorded.awaitsAcknowledgement) return Result.success(Unit)

        return runSuspendCatching {
            subscriptionStores.acknowledge(source, sourceId, recorded).getOrThrow()
            transactionManager.transactionOrThrow { subscriptionDataSource.markAcknowledged(source, sourceId) }
        }.onFailure {
            purchaseAcknowledgerLogger.warn("$source purchase could not be acknowledged: ${it::class.simpleName}")
        }
    }
}
