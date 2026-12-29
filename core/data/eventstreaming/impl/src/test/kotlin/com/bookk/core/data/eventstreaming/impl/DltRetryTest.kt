package com.bookk.core.data.eventstreaming.impl

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class DltRetryTest {

    @Test
    fun `should space the delayed retries out and give up after the last one`() = runUnitTest {
        given()
        val now = Instant.parse("2026-12-29T12:00:00Z")

        whenn()
        val waits = (0..4).map { delayedAttempts -> DltRetry.nextDelayedAttemptAt(delayedAttempts, now)?.minus(now) }

        then()
        assertEquals(listOf(1.minutes, 4.minutes, 16.minutes, null, null), waits)
    }
}
