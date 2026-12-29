package com.bookk.core.data.eventstreaming

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

object TakenMark {
    val DURATION = 2.minutes
    private val RENEWED_BEFORE_EXPIRY = 90.seconds

    fun until(now: Instant): Instant {
        return now + DURATION
    }

    fun renewedWhenExpiringBefore(now: Instant): Instant {
        return now + RENEWED_BEFORE_EXPIRY
    }
}
