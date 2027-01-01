package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.operation.DeleteUserBillingData
import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlin.uuid.Uuid

internal class DeleteUserBillingDataImpl(
    private val deletedUserDataSource: DeletedUserDataSource,
    private val subscriptionDataSource: SubscriptionDataSource,
    private val subscriptionOwnerDataSource: SubscriptionOwnerDataSource,
    private val transactionManager: TransactionManager,
) : DeleteUserBillingData {

    override suspend fun invoke(userId: Uuid): Result<Unit> = transactionManager.transaction {
        deletedUserDataSource.markDeleted(userId)
        subscriptionOwnerDataSource.getForUpdate(userId) ?: return@transaction

        subscriptionDataSource.deleteAll(userId)
        subscriptionOwnerDataSource.delete(userId)
    }
}
