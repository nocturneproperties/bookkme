package com.bookk.appointments.domain.impl.entity

import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.ClientReminders
import com.bookk.appointments.domain.api.entity.ReminderOffset
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.hours
import kotlin.uuid.Uuid

internal class ClientRemindersTest {

    @Test
    fun `should accept no reminders`() = runUnitTest {
        given()
        val reminders = ClientReminders(offsets = emptyList())

        whenn()
        val valid = reminders.isValid()

        then()
        assertTrue(valid)
    }

    @Test
    fun `should accept two different reminders`() = runUnitTest {
        given()
        val reminders = ClientReminders(offsets = listOf(ReminderOffset.ONE_DAY, ReminderOffset.TWO_HOURS))

        whenn()
        val valid = reminders.isValid()

        then()
        assertTrue(valid)
    }

    @Test
    fun `should refuse more than two reminders`() = runUnitTest {
        given()
        val reminders = ClientReminders(
            offsets = listOf(ReminderOffset.ONE_HOUR, ReminderOffset.TWO_HOURS, ReminderOffset.ONE_DAY),
        )

        whenn()
        val valid = reminders.isValid()

        then()
        assertFalse(valid)
    }

    @Test
    fun `should refuse the same reminder twice`() = runUnitTest {
        given()
        val reminders = ClientReminders(offsets = listOf(ReminderOffset.ONE_DAY, ReminderOffset.ONE_DAY))

        whenn()
        val valid = reminders.isValid()

        then()
        assertFalse(valid)
    }

    @Test
    fun `should remind clients one day ahead in new settings`() = runUnitTest {
        given()
        val businessId = Uuid.random()

        whenn()
        val settings = AppointmentSettings(businessId, TimeZone.UTC)

        then()
        assertEquals(ClientReminders(listOf(ReminderOffset.ONE_DAY)), settings.clientReminders)
    }

    @Test
    fun `should map each offset to its time before the appointment`() = runUnitTest {
        given()
        val offsets = ReminderOffset.entries

        whenn()
        val durations = offsets.map { it.before }

        then()
        assertEquals(listOf(1.hours, 2.hours, 24.hours, 48.hours), durations)
    }
}
