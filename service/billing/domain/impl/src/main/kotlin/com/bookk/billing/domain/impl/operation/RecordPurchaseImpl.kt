package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.recording.PurchaseAcknowledger
import com.bookk.billing.domain.impl.recording.SubscriptionBuyers
import com.bookk.billing.domain.impl.recording.SubscriptionRecorder
import com.bookk.billing.domain.impl.store.StoreReading
import com.bookk.billing.domain.impl.store.SubscriptionStores
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.onConstraintFailure
import kotlin.uuid.Uuid

internal class RecordPurchaseImpl(
    private val subscriptionStores: SubscriptionStores,
    private val subscriptionDataSource: SubscriptionDataSource,
    private val subscriptionOwnerDataSource: SubscriptionOwnerDataSource,
    private val deletedUserDataSource: DeletedUserDataSource,
    private val subscriptionBuyers: SubscriptionBuyers,
    private val subscriptionRecorder: SubscriptionRecorder,
    private val purchaseAcknowledger: PurchaseAcknowledger,
    private val transactionManager: TransactionManager,
) : RecordPurchase {

    override suspend fun invoke(
        userId: Uuid,
        isDemo: Boolean,
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
    ): Result<Unit> {
        if (isDemo) return Result.failure(RecordPurchase.Error.DemoRestricted())

        return when (val reading = subscriptionStores.read(source, sourceId)) {
            is StoreReading.Found -> {
                record(userId, source, sourceId, reading)
                    .onSuccess { purchaseAcknowledger.acknowledge(source, sourceId, reading.state) }
            }

            StoreReading.Unknown -> Result.failure(RecordPurchase.Error.PurchaseNotFound())

            StoreReading.Pending -> Result.failure(RecordPurchase.Error.PurchasePending())

            StoreReading.ProductUnknown -> Result.failure(RecordPurchase.Error.ProductUnknown())

            StoreReading.Unavailable -> Result.failure(RecordPurchase.Error.StoreUnavailable())
        }
    }

    private suspend fun record(
        userId: Uuid,
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
        reading: StoreReading.Found,
    ): Result<Unit> {
        return transactionManager.transaction {
            if (deletedUserDataSource.isDeletedForShare(userId)) throw Error.OperationNotAllowed()
            val owner = subscriptionOwnerDataSource.getOrCreateForUpdate(userId)
            val stored = subscriptionDataSource.find(source, sourceId)
            val buyerId = subscriptionBuyers.findUserId(source, reading.state, stored)
            if (buyerId != null && buyerId != userId) throw RecordPurchase.Error.PurchaseUsedByAnotherAccount()

            subscriptionRecorder.record(owner, source, sourceId, reading, stored)
        }.onConstraintFailure { throw RecordPurchase.Error.PurchaseUsedByAnotherAccount() }
    }
}
