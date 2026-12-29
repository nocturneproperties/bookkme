package com.bookk.core.data.eventstreaming

import kotlin.math.pow
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

object DltRetry {
    const val DEFAULT_MAX_ATTEMPTS = 3
    private const val BASE_BACKOFF_MILLIS = 200L
    private const val MAX_DELAYED_ATTEMPTS = 3
    private const val DELAYED_ATTEMPT_GROWTH = 4.0
    private val firstDelayedAttemptWait = 1.minutes

    fun dltTopic(topic: String, consumerGroup: String): String = "${topic}_${consumerGroup}_dlt"

    fun isExhausted(attempt: Int, maxAttempts: Int): Boolean = attempt >= maxAttempts

    fun backoffMillis(attempt: Int): Long = BASE_BACKOFF_MILLIS * (1L shl attempt.coerceAtMost(10))

    fun nextDelayedAttemptAt(delayedAttempts: Int, now: Instant): Instant? {
        if (delayedAttempts >= MAX_DELAYED_ATTEMPTS) return null
        return now + firstDelayedAttemptWait * DELAYED_ATTEMPT_GROWTH.pow(delayedAttempts)
    }
}
