package com.bookk.server.billing.client.api.event

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.core.data.eventstreaming.EventStreaming
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

sealed interface BillingEvent : EventStreaming.Event<String> {
    @Serializable
    data class EntitlementChanged(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val entitlement: Entitlement,
        @ProtoNumber(3) override val occurredAt: Instant = Clock.System.now(),
        @ProtoNumber(4) override val idempotencyKey: String = Uuid.random().toString(),
    ) : BillingEvent {
        @ProtoNumber(5)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "billing.entitlement_changed"
        }
    }
}
