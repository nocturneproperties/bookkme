package com.bookk.notifications.domain.impl

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.notifications.domain.api.DeleteDeviceByUUID
import com.bookk.notifications.domain.datasource.DeletedDeviceDataSource
import com.bookk.notifications.domain.datasource.DeviceDataSource
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DeleteDeviceByUUIDImpl(
    private val deviceDataSource: DeviceDataSource,
    private val deletedDeviceDataSource: DeletedDeviceDataSource,
    private val transactionManager: TransactionManager,
) : DeleteDeviceByUUID {
    override suspend fun invoke(
        authId: Uuid,
        deviceUUID: Uuid,
        deletedAt: Instant,
    ): Result<Unit> = transactionManager.transaction {
        deletedDeviceDataSource.markDeleted(authId, deviceUUID, deletedAt)
        deviceDataSource.deleteUpdatedBy(authId, deviceUUID, deletedAt)
    }
}
