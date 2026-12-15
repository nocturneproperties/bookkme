package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalized
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentChangedNotificationTest {

    private val appointmentId = Uuid.parse("0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44")
    private val businessId = Uuid.parse("5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d")
    private val from = Instant.parse("2027-03-11T14:30:00Z")

    private fun event(
        previousFrom: Instant = Instant.parse("2027-03-10T09:00:00Z"),
        servicesChanged: Boolean = false,
        serviceNames: List<String> = listOf("Haircut"),
    ) = AppointmentEvent.Changed(
        clientUserId = Uuid.random(),
        appointmentId = appointmentId,
        businessId = businessId,
        from = from,
        to = Instant.parse("2027-03-11T15:00:00Z"),
        previousFrom = previousFrom,
        servicesChanged = servicesChanged,
        timeZone = TimeZone.UTC,
        businessName = "Barbershop",
        serviceNames = serviceNames,
    )

    @Test
    fun `should be a personal appointment notification sent on every channel`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val notification = event.notification

        then()
        assertEquals(NotificationType.PERSONAL_APPOINTMENT, notification.type)
        assertTrue(notification.priorityChannels.isEmpty())
    }

    @Test
    fun `should replace the earlier pushes of the appointment`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("appointment:$appointmentId", subject?.key)
        assertEquals(
            mapOf(
                "type" to "appointment.changed",
                "appointmentId" to appointmentId.toString(),
                "businessId" to businessId.toString(),
            ),
            subject?.data,
        )
    }

    @Test
    fun `should tell the client in English when their appointment now is`() = runUnitTest {
        given()
        val event = event(servicesChanged = true, serviceNames = listOf("Haircut", "Beard"))
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)
        val email = event.notification.email(Language.EN)
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("Appointment changed", push.title)
        assertEquals("Your appointment (Haircut, Beard) at Barbershop is now on $whenText", push.body)
        assertEquals("Your appointment at Barbershop was changed", email.subject)
        assertEquals("Your appointment (Haircut, Beard) at Barbershop is now on $whenText.", email.body)
        assertEquals(email.body, text.text)
    }

    @Test
    fun `should tell the client in English which services their appointment now includes`() = runUnitTest {
        given()
        val event = event(previousFrom = from, servicesChanged = true, serviceNames = listOf("Haircut", "Haircut"))
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)
        val email = event.notification.email(Language.EN)

        then()
        assertEquals("Your appointment at Barbershop on $whenText now includes Haircut ×2", push.body)
        assertEquals("Your appointment at Barbershop on $whenText now includes Haircut ×2.", email.body)
    }

    @Test
    fun `should tell the client in Ukrainian without services`() = runUnitTest {
        given()
        val event = event(serviceNames = emptyList())
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val push = event.notification.push(Language.UK)
        val email = event.notification.email(Language.UK)

        then()
        assertEquals("Запис змінено", push.title)
        assertEquals("Ваш запис у Barbershop тепер на $whenText", push.body)
        assertEquals("Ваш запис у Barbershop змінено", email.subject)
        assertEquals("Ваш запис у Barbershop тепер на $whenText.", email.body)
    }

    @Test
    fun `should tell the client in Ukrainian which services their appointment now includes`() = runUnitTest {
        given()
        val event = event(previousFrom = from, servicesChanged = true)
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val text = event.notification.text(Language.UK)

        then()
        assertEquals("Ваш запис у Barbershop — $whenText тепер включає: Haircut.", text.text)
    }

    @Test
    fun `should tell the client in Polish`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val push = event.notification.push(Language.PL)
        val email = event.notification.email(Language.PL)

        then()
        assertEquals("Wizyta zmieniona", push.title)
        assertEquals("Twoja wizyta (Haircut) w Barbershop jest teraz na $whenText", push.body)
        assertEquals("Twoja wizyta w Barbershop została zmieniona", email.subject)
    }

    @Test
    fun `should tell the client in Polish which services their appointment now includes`() = runUnitTest {
        given()
        val event = event(previousFrom = from, servicesChanged = true)
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val push = event.notification.push(Language.PL)

        then()
        assertEquals("Twoja wizyta w Barbershop — $whenText obejmuje teraz: Haircut", push.body)
    }
}
