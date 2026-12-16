package com.bookk.notifications.domain.impl

import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.notifications.client.NotificationsEvent
import com.bookk.notifications.domain.api.UpdatePushNotificationToken
import com.bookk.notifications.domain.api.entity.Device
import com.bookk.notifications.domain.datasource.DeviceDataSource
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class UpdatePushNotificationTokenImpl(
    private val deviceDataSource: DeviceDataSource,
    private val eventProducer: StandardEventProducer,
    private val transactionManager: TransactionManager,
) : UpdatePushNotificationToken {
    override suspend fun invoke(authId: Uuid, deviceUuid: Uuid, token: String) = transactionManager.transaction {
        val device = deviceDataSource.updateToken(authId = authId, deviceUuid = deviceUuid, token = token)

        val replacedDevices = deviceDataSource.getOlderDevicesWithSameToken(authId, deviceUuid)
        announceReplaced(replacedDevices, by = device)
        device
    }

    private suspend fun announceReplaced(replacedDevices: List<Uuid>, by: Device) {
        val replacedAt = Clock.System.now()
        replacedDevices.forEach { replaced ->
            eventProducer.send(NotificationsEvent.DeviceReplaced(by.authId, replaced, by.deviceUuid, replacedAt))
        }
    }
}
