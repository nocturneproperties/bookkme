package com.bookk.notifications.client

import com.bookk.core.data.eventstreaming.EventStreaming
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface NotificationsEvent : EventStreaming.Event<String> {
    @Serializable
    data class DeviceReplaced(
        @ProtoNumber(1) val authId: Uuid,
        @ProtoNumber(2) val deviceUuid: Uuid,
        @ProtoNumber(3) val replacedBy: Uuid,
        @ProtoNumber(4) val replacedAt: Instant,
        @ProtoNumber(5) override val idempotencyKey: String = Uuid.random().toString(),
    ) : NotificationsEvent {
        @ProtoNumber(6)
        override val topic: String = TOPIC
        override val partitionKey: String get() = authId.toString()
        override val occurredAt: Instant get() = replacedAt

        companion object {
            const val TOPIC = "notifications.device_replaced"
        }
    }
}
