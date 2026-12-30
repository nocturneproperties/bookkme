package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.operation.DeleteExpiredTombstones
import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

internal class DeleteExpiredTombstonesImpl(
    private val deletedUserDataSource: DeletedUserDataSource,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : DeleteExpiredTombstones {

    override suspend fun invoke(): Result<Unit> = transactionManager.transaction(TransactionIsolation.READ_COMMITTED) {
        deletedUserDataSource.deleteMarkedBefore(clock.now() - RETENTION)
    }

    private companion object {
        val RETENTION = 60.days
    }
}
