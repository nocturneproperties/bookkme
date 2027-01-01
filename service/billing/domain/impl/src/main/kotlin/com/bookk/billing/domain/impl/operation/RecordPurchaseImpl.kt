package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.billing.domain.datasource.StoredSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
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
    private val subscriptionRecorder: SubscriptionRecorder,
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
            is StoreReading.Found -> record(userId, source, sourceId, reading)
            StoreReading.Unknown -> Result.failure(RecordPurchase.Error.PurchaseNotFound())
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
            if (isOfAnotherAccount(userId, reading, stored)) throw RecordPurchase.Error.PurchaseUsedByAnotherAccount()

            subscriptionRecorder.record(owner, source, sourceId, reading, stored)
        }.onConstraintFailure { throw RecordPurchase.Error.PurchaseUsedByAnotherAccount() }
    }

    private suspend fun isOfAnotherAccount(
        userId: Uuid,
        reading: StoreReading.Found,
        stored: StoredSubscription?,
    ): Boolean {
        val buyerId = stored?.userId ?: reading.state.purchaseAccountId?.let {
            subscriptionOwnerDataSource.findUserId(it)
        }
        return buyerId != null && buyerId != userId
    }
}
