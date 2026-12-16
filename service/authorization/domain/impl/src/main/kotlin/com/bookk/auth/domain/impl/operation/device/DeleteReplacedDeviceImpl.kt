package com.bookk.auth.domain.impl.operation.device

import com.bookk.auth.domain.api.device.operation.DeleteReplacedDevice
import com.bookk.auth.domain.datasource.DeviceDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.auth.client.AuthEvent
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DeleteReplacedDeviceImpl(
    private val deviceDataSource: DeviceDataSource,
    private val eventProducer: StandardEventProducer,
    private val transactionManager: TransactionManager,
) : DeleteReplacedDevice {

    override suspend fun invoke(
        authId: Uuid,
        deviceUuid: Uuid,
        replacedAt: Instant,
    ): Result<Unit> = transactionManager.transaction {
        val device = deviceDataSource.getDeviceByAuthIdAndUUIDForUpdate(authId, deviceUuid) ?: return@transaction
        if (device.deviceInfo.signedInAfter(replacedAt)) return@transaction

        deviceDataSource.deleteDevice(device.deviceInfo.id)
        eventProducer.send(AuthEvent.DeviceDeleted(deviceUuid, authId = authId))
    }
}
