package com.bookk.notifications.domain.impl

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.notifications.domain.api.DeletePushNotificationToken
import com.bookk.notifications.domain.datasource.DeviceDataSource
import kotlin.uuid.Uuid

internal class DeletePushNotificationTokenImpl(
    private val deviceDataSource: DeviceDataSource,
    private val transactionManager: TransactionManager,
) : DeletePushNotificationToken {
    override suspend fun invoke(authId: Uuid, deviceUuid: Uuid): Result<Unit> = transactionManager.transaction {
        deviceDataSource.updateToken(authId = authId, deviceUuid = deviceUuid, token = null)
    }
}
