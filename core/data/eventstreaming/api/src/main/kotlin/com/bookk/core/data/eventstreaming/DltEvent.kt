package com.bookk.core.data.eventstreaming

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class DltEvent(
    @ProtoNumber(1) val payload: ByteArray,
    @ProtoNumber(2) val originalTopic: String,
    @ProtoNumber(3) val attempt: Int = 0,
    @ProtoNumber(4) override val topic: String,
    @ProtoNumber(5) override val idempotencyKey: String = Uuid.random().toString(),
    @ProtoNumber(6) val dataSubject: DataSubjectIds?,
    @ProtoNumber(7) val delayedAttempts: Int = 0,
    @ProtoNumber(8) override val occurredAt: Instant = Clock.System.now(),
) : EventStreaming.Event<String> {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DltEvent) return false
        return payload.contentEquals(other.payload) &&
            originalTopic == other.originalTopic &&
            attempt == other.attempt &&
            topic == other.topic &&
            idempotencyKey == other.idempotencyKey &&
            dataSubject == other.dataSubject &&
            delayedAttempts == other.delayedAttempts &&
            occurredAt == other.occurredAt
    }

    override fun hashCode(): Int {
        var result = payload.contentHashCode()
        result = 31 * result + originalTopic.hashCode()
        result = 31 * result + attempt
        result = 31 * result + topic.hashCode()
        result = 31 * result + idempotencyKey.hashCode()
        result = 31 * result + dataSubject.hashCode()
        result = 31 * result + delayedAttempts
        result = 31 * result + occurredAt.hashCode()
        return result
    }

    companion object {
        fun stub(
            payload: ByteArray = byteArrayOf(),
            originalTopic: String = "topic",
            attempt: Int = DltRetry.DEFAULT_MAX_ATTEMPTS,
            idempotencyKey: String = Uuid.random().toString(),
            dataSubject: DataSubjectIds? = null,
            delayedAttempts: Int = 0,
        ): DltEvent {
            return DltEvent(
                payload = payload,
                originalTopic = originalTopic,
                attempt = attempt,
                topic = originalTopic,
                idempotencyKey = idempotencyKey,
                dataSubject = dataSubject,
                delayedAttempts = delayedAttempts,
            )
        }
    }
}
