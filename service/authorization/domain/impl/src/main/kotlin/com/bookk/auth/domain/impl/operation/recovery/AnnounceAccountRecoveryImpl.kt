package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.recovery.operation.AnnounceAccountRecovery
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.domain.entity.throwIfAnyFailed
import com.bookk.server.auth.client.AuthEvent
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.uuid.Uuid

internal class AnnounceAccountRecoveryImpl(
    private val accountDataSource: AccountDataSource,
    private val eventProducer: StandardEventProducer,
    private val transactionManager: TransactionManager,
) : AnnounceAccountRecovery {
    override suspend fun invoke(): Result<Unit> = runSuspendCatching {
        val requested = transactionManager.transactionOrThrow {
            accountDataSource.getRequestedRecoveryNotices(ACCOUNTS_PER_RUN)
        }

        requested.map { announce(it) }.throwIfAnyFailed()
    }

    private suspend fun announce(authId: Uuid): Result<Unit> = runSuspendCatching {
        transactionManager.transactionOrThrow {
            val account = accountDataSource.getAuthRecordByIdForUpdate(authId)?.takeIf { it.isRecoveryNoticeDue }
                ?: return@transactionOrThrow

            val allowedUntil = Clock.System.now() + RECOVERY_LENGTH
            accountDataSource.announceRecovery(account.id, allowedUntil)
            eventProducer.send(AuthEvent.AccountRecoveryOpened(account.userId, allowedUntil))
        }
    }

    private companion object {
        const val ACCOUNTS_PER_RUN = 100
        val RECOVERY_LENGTH = 7.days
    }
}
