package com.bookk.auth.domain.impl.operation

import com.bookk.auth.domain.api.delete_account.operation.CancelAccountDeletion
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlin.uuid.Uuid

internal class CancelAccountDeletionImpl(
    private val accountDataSource: AccountDataSource,
    private val accountDeletionScheduler: AccountDeletionScheduler,
    private val transactionManager: TransactionManager,
) : CancelAccountDeletion {

    override suspend fun invoke(userId: Uuid): Result<Unit> = transactionManager.transaction {
        val account = accountDataSource.lockAccountOfUser(userId) ?: return@transaction

        accountDeletionScheduler.cancel(account.id, userId)
    }
}
