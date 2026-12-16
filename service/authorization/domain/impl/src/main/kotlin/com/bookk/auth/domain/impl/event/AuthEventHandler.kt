package com.bookk.auth.domain.impl.event

import com.bookk.auth.domain.api.device.operation.DeleteReplacedDevice
import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.core.data.eventstreaming.StandardEventConsumer
import com.bookk.core.data.eventstreaming.registerResultReceiver
import com.bookk.notifications.client.NotificationsEvent
import kotlinx.coroutines.CoroutineScope

internal class AuthEventHandler(
    private val consumer: StandardEventConsumer,
    private val deleteReplacedDevice: DeleteReplacedDevice,
) : EventHandler {
    override fun start(scope: CoroutineScope) {
        consumer
            .registerResultReceiver(
                NotificationsEvent.DeviceReplaced.TOPIC,
            ) { event: NotificationsEvent.DeviceReplaced ->
                deleteReplacedDevice(event.authId, event.deviceUuid, event.replacedAt)
            }
            .start(scope)
    }
}
