package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming
import kotlin.time.Instant
import kotlin.uuid.Uuid

data class EmbeddedDltEvent(
    val originalEvent: EventStreaming.Event<String>,
    val attempt: Int,
    val delayedAttempts: Int,
    override val topic: String,
    override val idempotencyKey: String = Uuid.random().toString(),
) : EventStreaming.Event<String> {
    override val occurredAt: Instant get() = originalEvent.occurredAt
}
