package com.bookk.notifications.domain.impl.notification.renderer

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Instant

internal class DateTimeFormattingTest {

    @Test
    fun `should format instant in English using UTC`() = runUnitTest {
        given()
        val instant = Instant.parse("2026-03-05T14:30:00Z")

        whenn()
        val formatted = instant.formatLocalized(TimeZone.UTC, Language.EN)

        then()
        assertEquals("Mar 5, 2026 2:30 PM", formatted)
    }

    @Test
    fun `should format instant in Ukrainian using UTC`() = runUnitTest {
        given()
        val instant = Instant.parse("2026-03-05T14:30:00Z")

        whenn()
        val formatted = instant.formatLocalized(TimeZone.UTC, Language.UK)

        then()
        assertEquals("5 березня 2026 р., 14:30", formatted)
    }

    @Test
    fun `should format instant in Polish using UTC`() = runUnitTest {
        given()
        val instant = Instant.parse("2026-03-05T14:30:00Z")

        whenn()
        val formatted = instant.formatLocalized(TimeZone.UTC, Language.PL)

        then()
        assertEquals("5 marca 2026, 14:30", formatted)
    }

    @Test
    fun `should convert to the given time zone before formatting`() = runUnitTest {
        given()
        val instant = Instant.parse("2026-03-05T22:30:00Z")

        whenn()
        val formatted = instant.formatLocalized(TimeZone.of("Pacific/Auckland"), Language.EN)

        then()
        assertEquals("Mar 6, 2026 11:30 AM", formatted)
    }

    @Test
    fun `should format only the date in each language`() = runUnitTest {
        given()
        val instant = Instant.parse("2026-03-05T07:05:00Z")

        whenn()
        val formatted = Language.entries.associateWith { instant.formatLocalizedDate(TimeZone.UTC, it) }

        then()
        val expected = mapOf(
            Language.EN to "Mar 5, 2026",
            Language.UK to "5 березня 2026 року",
            Language.PL to "5 marca 2026",
        )
        assertEquals(expected, formatted)
    }

    @Test
    fun `should format only the time of day in each language`() = runUnitTest {
        given()
        val instant = Instant.parse("2026-03-05T07:05:00Z")

        whenn()
        val formatted = Language.entries.associateWith { instant.formatLocalizedTime(TimeZone.UTC, it) }

        then()
        assertEquals(mapOf(Language.EN to "7:05 AM", Language.UK to "07:05", Language.PL to "07:05"), formatted)
    }
}
