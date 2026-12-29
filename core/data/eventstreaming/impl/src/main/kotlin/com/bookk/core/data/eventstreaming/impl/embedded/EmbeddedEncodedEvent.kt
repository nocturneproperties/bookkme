package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.trace.Trace
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Instant

class EmbeddedEncodedEvent(
    override val topic: String,
    override val partitionKey: String?,
    val payload: ByteArray,
    val dataSubject: DataSubject?,
    val trace: Trace?,
    override val idempotencyKey: String = "$topic-${UUID.nameUUIDFromBytes(payload)}",
    override val occurredAt: Instant = Clock.System.now(),
) : EventStreaming.Event<String> {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EmbeddedEncodedEvent) return false
        return topic == other.topic &&
            partitionKey == other.partitionKey &&
            payload.contentEquals(other.payload) &&
            dataSubject == other.dataSubject &&
            trace == other.trace &&
            idempotencyKey == other.idempotencyKey &&
            occurredAt == other.occurredAt
    }

    override fun hashCode(): Int {
        var result = topic.hashCode()
        result = 31 * result + (partitionKey?.hashCode() ?: 0)
        result = 31 * result + payload.contentHashCode()
        result = 31 * result + dataSubject.hashCode()
        result = 31 * result + trace.hashCode()
        result = 31 * result + idempotencyKey.hashCode()
        result = 31 * result + occurredAt.hashCode()
        return result
    }
}
