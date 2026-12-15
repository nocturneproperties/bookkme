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

internal class AppointmentRequestUpdatedNotificationTest {

    private val requestId = Uuid.parse("0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44")
    private val businessId = Uuid.parse("5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d")

    private val from = Instant.parse("2027-03-11T14:30:00Z")

    private fun event(
        serviceNames: List<String> = listOf("Haircut"),
        previousFrom: Instant = Instant.parse("2027-03-10T09:00:00Z"),
        servicesChanged: Boolean = false,
        employeeChanged: Boolean = false,
    ) = AppointmentEvent.RequestUpdated(
        clientUserId = Uuid.random(),
        requestId = requestId,
        businessId = businessId,
        from = from,
        to = Instant.parse("2027-03-11T15:00:00Z"),
        timeZone = TimeZone.UTC,
        businessName = "Barbershop",
        serviceNames = serviceNames,
        previousFrom = previousFrom,
        servicesChanged = servicesChanged,
        employeeChanged = employeeChanged,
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
    fun `should replace the earlier pushes of the request`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("appointment_request:$requestId", subject?.key)
        assertEquals(
            mapOf(
                "type" to "appointment.request_updated",
                "appointmentRequestId" to requestId.toString(),
                "businessId" to businessId.toString(),
            ),
            subject?.data,
        )
    }

    @Test
    fun `should tell the client in English when their request now is`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)
        val email = event.notification.email(Language.EN)
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("Request changed", push.title)
        assertEquals("Your request (Haircut) for Barbershop is now on $whenText", push.body)
        assertEquals("Your request for Barbershop was changed", email.subject)
        assertEquals("Your request (Haircut) for Barbershop is now on $whenText.", email.body)
        assertEquals(email.body, text.text)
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
        assertEquals("Запит змінено", push.title)
        assertEquals("Ваш запит до Barbershop тепер на $whenText", push.body)
        assertEquals("Ваш запит до Barbershop змінено", email.subject)
        assertEquals("Ваш запит до Barbershop тепер на $whenText.", email.body)
    }

    @Test
    fun `should tell the client in Polish`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val push = event.notification.push(Language.PL)
        val text = event.notification.text(Language.PL)

        then()
        assertEquals("Prośba zmieniona", push.title)
        assertEquals("Twoja prośba o wizytę (Haircut) w Barbershop jest teraz na $whenText", push.body)
        assertEquals("Twoja prośba o wizytę (Haircut) w Barbershop jest teraz na $whenText.", text.text)
    }

    @Test
    fun `should tell the client in English which services their request now includes`() = runUnitTest {
        given()
        val event = event(previousFrom = from, servicesChanged = true, serviceNames = listOf("Haircut", "Beard"))
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)
        val email = event.notification.email(Language.EN)

        then()
        assertEquals("Your request for Barbershop on $whenText now includes Haircut, Beard", push.body)
        assertEquals("Your request for Barbershop on $whenText now includes Haircut, Beard.", email.body)
    }

    @Test
    fun `should tell the client in English that another specialist has their request`() = runUnitTest {
        given()
        val event = event(employeeChanged = true, servicesChanged = true)
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("Your request (Haircut) for Barbershop on $whenText is now with another specialist", push.body)
        assertEquals("Your request (Haircut) for Barbershop on $whenText is now with another specialist.", text.text)
    }

    @Test
    fun `should tell the client in Ukrainian that another specialist has their request`() = runUnitTest {
        given()
        val event = event(serviceNames = emptyList(), employeeChanged = true)
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("Ваш запит до Barbershop — $whenText тепер в іншого фахівця", push.body)
    }

    @Test
    fun `should tell the client in Ukrainian which services their request now includes`() = runUnitTest {
        given()
        val event = event(previousFrom = from, servicesChanged = true)
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val text = event.notification.text(Language.UK)

        then()
        assertEquals("Ваш запит до Barbershop — $whenText тепер включає: Haircut.", text.text)
    }

    @Test
    fun `should tell the client in Polish that another specialist has their request`() = runUnitTest {
        given()
        val event = event(employeeChanged = true)
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val push = event.notification.push(Language.PL)

        then()
        assertEquals(
            "Twoja prośba o wizytę (Haircut) w Barbershop — $whenText jest teraz u innego specjalisty",
            push.body,
        )
    }

    @Test
    fun `should tell the client in Polish which services their request now includes`() = runUnitTest {
        given()
        val event = event(previousFrom = from, servicesChanged = true)
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val email = event.notification.email(Language.PL)

        then()
        assertEquals("Twoja prośba o wizytę w Barbershop — $whenText obejmuje teraz: Haircut.", email.body)
    }
}
