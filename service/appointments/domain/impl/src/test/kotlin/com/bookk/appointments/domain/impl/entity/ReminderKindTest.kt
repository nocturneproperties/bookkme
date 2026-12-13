package com.bookk.appointments.domain.impl.entity

import com.bookk.appointments.domain.api.entity.ReminderCandidate
import com.bookk.appointments.domain.api.entity.ReminderKind
import com.bookk.appointments.domain.api.entity.ReminderOffset
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class ReminderKindTest {

    private val now = Instant.parse("2027-03-10T12:00:00Z")

    @Test
    fun `should have one client kind per offset`() = runUnitTest {
        given()
        val offsets = ReminderOffset.entries

        whenn()
        val kinds = offsets.map { ReminderKind.of(it) }

        then()
        assertEquals(ReminderKind.client, kinds)
        assertEquals(offsets, kinds.map { it.clientOffset })
        assertEquals(offsets.map { it.before }, kinds.map { it.before })
    }

    @Test
    fun `should remind employees fifteen minutes ahead`() = runUnitTest {
        given()
        val kind = ReminderKind.EMPLOYEE_BEFORE_APPOINTMENT

        whenn()
        val before = kind.before

        then()
        assertEquals(15.minutes, before)
    }

    @Test
    fun `should look for client appointments whose reminder time passed within the last half hour`() = runUnitTest {
        given()
        val kind = ReminderKind.CLIENT_ONE_DAY

        whenn()
        val window = kind.startsWithin(now)

        then()
        assertEquals((now + 24.hours - 30.minutes)..(now + 24.hours), window)
    }

    @Test
    fun `should look for employee appointments starting within fifteen minutes`() = runUnitTest {
        given()
        val kind = ReminderKind.EMPLOYEE_BEFORE_APPOINTMENT

        whenn()
        val window = kind.startsWithin(now)

        then()
        assertEquals(now..(now + 15.minutes), window)
    }

    @Test
    fun `should be due for an appointment booked before its reminder time`() = runUnitTest {
        given()
        val candidate = ReminderCandidate.stub(from = now + 2.hours, changedAt = now - 1.hours)

        whenn()
        val due = ReminderKind.CLIENT_TWO_HOURS.isDue(candidate)

        then()
        assertTrue(due)
    }

    @Test
    fun `should be due for an appointment booked exactly at its reminder time`() = runUnitTest {
        given()
        val candidate = ReminderCandidate.stub(from = now + 2.hours, changedAt = now)

        whenn()
        val due = ReminderKind.CLIENT_TWO_HOURS.isDue(candidate)

        then()
        assertTrue(due)
    }

    @Test
    fun `should not be due for an appointment booked or moved after its reminder time`() = runUnitTest {
        given()
        val candidate = ReminderCandidate.stub(from = now + 2.hours, changedAt = now + 1.minutes)

        whenn()
        val due = ReminderKind.CLIENT_TWO_HOURS.isDue(candidate)

        then()
        assertFalse(due)
    }
}
