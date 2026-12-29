package com.bookk.core.data.eventstreaming

import com.bookk.core.trace.Trace
import kotlin.time.Instant
import kotlin.uuid.Uuid

data class ExhaustedEvent(
    val id: Uuid,
    val originalTopic: String,
    val payload: ParkedPayload,
    val delayedAttempts: Int,
    val parkedAt: Instant,
    val trace: Trace?,
) {
    companion object {
        fun stub(
            id: Uuid = Uuid.random(),
            originalTopic: String = "topic",
            payload: ParkedPayload = ParkedPayload.Readable(byteArrayOf()),
            delayedAttempts: Int = 0,
            parkedAt: Instant = Instant.fromEpochMilliseconds(0),
            trace: Trace? = null,
        ): ExhaustedEvent {
            return ExhaustedEvent(
                id = id,
                originalTopic = originalTopic,
                payload = payload,
                delayedAttempts = delayedAttempts,
                parkedAt = parkedAt,
                trace = trace,
            )
        }
    }
}

sealed interface ParkedPayload {
    class Readable(val bytes: ByteArray) : ParkedPayload {
        override fun equals(other: Any?): Boolean {
            return other is Readable && bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int {
            return bytes.contentHashCode()
        }
    }

    data object SubjectErased : ParkedPayload

    data class Unreadable(val reason: String) : ParkedPayload
}
