package com.bookk.appointments.data.datasource

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import kotlin.time.Instant

internal fun assertStampedBetween(before: Instant, after: Instant, actual: Instant?) {
    val earliest = Instant.fromEpochMilliseconds(before.toEpochMilliseconds())
    assertNotNull(actual)
    assertTrue(actual!! in earliest..after, "$actual is not between $earliest and $after")
}
