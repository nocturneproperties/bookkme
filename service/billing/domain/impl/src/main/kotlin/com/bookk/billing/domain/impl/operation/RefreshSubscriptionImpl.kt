package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.recording.PurchaseAcknowledger
import com.bookk.billing.domain.impl.recording.SubscriptionBuyers
import com.bookk.billing.domain.impl.recording.SubscriptionRecorder
import com.bookk.billing.domain.impl.store.StoreReading
import com.bookk.billing.domain.impl.store.SubscriptionStores
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import kotlin.uuid.Uuid

internal class RefreshSubscriptionImpl(
    private val subscriptionStores: SubscriptionStores,
    private val subscriptionDataSource: SubscriptionDataSource,
    private val subscriptionOwnerDataSource: SubscriptionOwnerDataSource,
    private val subscriptionBuyers: SubscriptionBuyers,
    private val subscriptionRecorder: SubscriptionRecorder,
    private val purchaseAcknowledger: PurchaseAcknowledger,
    private val transactionManager: TransactionManager,
) : RefreshSubscription {

    override suspend fun invoke(source: SubscriptionSource, sourceId: SourceSubscriptionId): Result<Unit> {
        return when (val reading = subscriptionStores.read(source, sourceId)) {
            is StoreReading.Found -> record(source, sourceId, reading)

            StoreReading.Unknown, StoreReading.Pending -> Result.success(Unit)

            StoreReading.ProductUnknown, StoreReading.Unavailable -> {
                Result.failure(RefreshSubscription.Error.StoreUnavailable())
            }
        }
    }

    private suspend fun record(
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
        reading: StoreReading.Found,
    ): Result<Unit> = runSuspendCatching {
        val isRecorded = recordForOwner(source, sourceId, reading)
        if (!isRecorded) return@runSuspendCatching

        purchaseAcknowledger
            .acknowledge(source, sourceId, reading.state)
            .onFailure { throw RefreshSubscription.Error.StoreUnavailable() }
    }

    private suspend fun recordForOwner(
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
        reading: StoreReading.Found,
    ): Boolean {
        val ownerId = findOwnerId(source, sourceId, reading) ?: return false

        return transactionManager.transactionOrThrow {
            val owner = subscriptionOwnerDataSource.getForUpdate(ownerId) ?: return@transactionOrThrow false
            val stored = subscriptionDataSource.find(source, sourceId)

            subscriptionRecorder.record(owner, source, sourceId, reading, stored)
            true
        }
    }

    private suspend fun findOwnerId(
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
        reading: StoreReading.Found,
    ): Uuid? = transactionManager.transactionOrThrow {
        val stored = subscriptionDataSource.find(source, sourceId)
        subscriptionBuyers.findUserId(source, reading.state, stored)
    }
}
