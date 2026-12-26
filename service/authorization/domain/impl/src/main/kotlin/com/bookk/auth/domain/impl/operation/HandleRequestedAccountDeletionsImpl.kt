package com.bookk.auth.domain.impl.operation

import com.bookk.auth.domain.api.delete_account.entity.DeletionRequest
import com.bookk.auth.domain.api.delete_account.entity.RequestedAccountDeletion
import com.bookk.auth.domain.api.delete_account.operation.HandleRequestedAccountDeletions
import com.bookk.auth.domain.datasource.AccountDeletionDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.domain.entity.throwIfAnyFailed
import kotlin.uuid.Uuid

internal class HandleRequestedAccountDeletionsImpl(
    private val accountDeletionDataSource: AccountDeletionDataSource,
    private val accountDeletionScheduler: AccountDeletionScheduler,
    private val transactionManager: TransactionManager,
) : HandleRequestedAccountDeletions {

    override suspend fun invoke(): Result<Unit> = runSuspendCatching {
        val requested = transactionManager.transactionOrThrow {
            accountDeletionDataSource.getRequested(ACCOUNTS_PER_RUN)
        }

        requested.map { handle(it) }.throwIfAnyFailed()
    }

    private suspend fun handle(authId: Uuid): Result<Unit> = runSuspendCatching {
        transactionManager.transactionOrThrow {
            val requested = accountDeletionDataSource.getRequestForUpdate(authId)?.takeIf { it.isReady }
                ?: return@transactionOrThrow

            carryOut(requested)
            accountDeletionDataSource.clearRequest(authId)
        }
    }

    private suspend fun carryOut(requested: RequestedAccountDeletion) {
        if (requested.request == DeletionRequest.CANCEL) {
            accountDeletionScheduler.cancel(requested.authId, requested.userId)
        } else {
            accountDeletionScheduler.schedule(requested.authId, requested.userId)
        }
    }

    private companion object {
        const val ACCOUNTS_PER_RUN = 100
    }
}
