package com.bookk.notifications.domain.impl

import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.notifications.domain.api.DeleteExpiredTombstones
import com.bookk.notifications.domain.datasource.DeletedDeviceDataSource
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

internal class DeleteExpiredTombstonesImpl(
    private val deletedDeviceDataSource: DeletedDeviceDataSource,
    private val transactionManager: TransactionManager,
) : DeleteExpiredTombstones {
    override suspend fun invoke(): Result<Unit> = transactionManager.transaction(TransactionIsolation.READ_COMMITTED) {
        deletedDeviceDataSource.deleteMarkedBefore(Clock.System.now() - RETENTION)
    }

    companion object {
        val RETENTION = 60.days
    }
}
