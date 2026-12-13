package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.entity.CommunicationChannel
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalized
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentReminderNotificationTest {

    private val appointmentId = Uuid.parse("0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44")
    private val businessId = Uuid.parse("5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d")

    private fun event(serviceNames: List<String> = listOf("Haircut")) = AppointmentEvent.Reminder(
        clientUserId = Uuid.random(),
        appointmentId = appointmentId,
        businessId = businessId,
        from = Instant.parse("2027-03-11T14:30:00Z"),
        to = Instant.parse("2027-03-11T15:00:00Z"),
        timeZone = TimeZone.UTC,
        businessName = "Barbershop",
        address = "1 Main St",
        serviceNames = serviceNames,
    )

    @Test
    fun `should be an appointment notification`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val type = event.notification.type

        then()
        assertEquals(NotificationType.PERSONAL_REMINDER, type)
    }

    @Test
    fun `should prefer push and Telegram over email`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val priorityChannels = event.notification.priorityChannels

        then()
        assertEquals(
            setOf(CommunicationChannel.PUSH_NOTIFICATIONS, CommunicationChannel.TELEGRAM),
            priorityChannels,
        )
    }

    @Test
    fun `should open the appointment when the push is tapped`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("appointment:$appointmentId", subject?.key)
        assertEquals(
            mapOf(
                "type" to "appointment.reminder",
                "appointmentId" to appointmentId.toString(),
                "businessId" to businessId.toString(),
            ),
            subject?.data,
        )
    }

    @Test
    fun `should render English push content`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("Your appointment is coming up", push.title)
        assertEquals("Haircut at Barbershop on $whenText", push.body)
    }

    @Test
    fun `should render Ukrainian push content`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("Ваш запис вже скоро", push.title)
        assertEquals("Haircut у Barbershop — $whenText", push.body)
    }

    @Test
    fun `should render Polish push content`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val push = event.notification.push(Language.PL)

        then()
        assertEquals("Twoja wizyta już wkrótce", push.title)
        assertEquals("Haircut w Barbershop — $whenText", push.body)
    }

    @Test
    fun `should render English email content with the address`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val email = event.notification.email(Language.EN)

        then()
        assertEquals("Your appointment at Barbershop is coming up", email.subject)
        assertEquals("Just a reminder: Haircut at Barbershop on $whenText. Address: 1 Main St.", email.body)
    }

    @Test
    fun `should render English text content`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("Your appointment is coming up: Haircut at Barbershop on $whenText.", text.text)
    }

    @Test
    fun `should render English push content without services`() = runUnitTest {
        given()
        val event = event(serviceNames = emptyList())
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("Appointment at Barbershop on $whenText", push.body)
    }

    @Test
    fun `should render Ukrainian email content without services`() = runUnitTest {
        given()
        val event = event(serviceNames = emptyList())
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val email = event.notification.email(Language.UK)

        then()
        assertEquals("Ваш запис у Barbershop вже скоро", email.subject)
        assertEquals("Нагадуємо: запис у Barbershop — $whenText. Адреса: 1 Main St.", email.body)
    }

    @Test
    fun `should render Polish text content without services`() = runUnitTest {
        given()
        val event = event(serviceNames = emptyList())
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val text = event.notification.text(Language.PL)

        then()
        assertEquals("Twoja wizyta już wkrótce: w Barbershop — $whenText.", text.text)
    }

    @Test
    fun `should count repeated services in the push`() = runUnitTest {
        given()
        val event = event(serviceNames = listOf("Haircut", "Haircut"))
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("Haircut ×2 at Barbershop on $whenText", push.body)
    }
}
