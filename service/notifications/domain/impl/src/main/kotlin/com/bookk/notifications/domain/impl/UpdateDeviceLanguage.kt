package com.bookk.notifications.domain.impl

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Language
import com.bookk.notifications.domain.datasource.DeletedDeviceDataSource
import com.bookk.notifications.domain.datasource.DeviceDataSource
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateDeviceLanguage(
    private val deviceDataSource: DeviceDataSource,
    private val deletedDeviceDataSource: DeletedDeviceDataSource,
    private val transactionManager: TransactionManager,
) {
    suspend operator fun invoke(
        authId: Uuid,
        deviceUuid: Uuid,
        language: Language,
        updatedAt: Instant,
    ): Result<Unit> = transactionManager.transaction {
        if (deletedDeviceDataSource.isDeletedSinceForShare(authId, deviceUuid, updatedAt)) return@transaction

        deviceDataSource.updateLanguage(authId, deviceUuid, language, updatedAt)
    }
}
