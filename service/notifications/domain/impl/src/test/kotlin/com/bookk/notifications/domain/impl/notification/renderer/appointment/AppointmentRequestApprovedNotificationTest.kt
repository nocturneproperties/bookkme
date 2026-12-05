package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalized
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentRequestApprovedNotificationTest {

    private fun event(
        appointmentId: Uuid? = Uuid.random(),
        businessId: Uuid? = Uuid.random(),
    ) = AppointmentEvent.RequestApproved(
        clientUserId = Uuid.random(),
        employeeUserId = Uuid.random(),
        from = Instant.parse("2026-03-05T14:30:00Z"),
        to = Instant.parse("2026-03-05T15:00:00Z"),
        timeZone = TimeZone.UTC,
        businessName = "Barbershop",
        address = "1 Main St",
        price = "USD 20.00",
        appointmentId = appointmentId,
        businessId = businessId,
    )

    @Test
    fun `should identify the push by the appointment id`() = runUnitTest {
        given()
        val event = event(
            appointmentId = Uuid.parse("0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44"),
            businessId = Uuid.parse("5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d"),
        )

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("appointment:0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44", subject?.key)
        assertEquals(
            mapOf(
                "type" to "appointment.request_approved",
                "appointmentId" to "0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44",
                "businessId" to "5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d",
            ),
            subject?.data,
        )
    }

    @Test
    fun `should leave the push unidentified for an event without the appointment id`() = runUnitTest {
        given()
        val event = event(appointmentId = null)

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertNull(subject)
    }

    @Test
    fun `should render English push content`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("Appointment confirmed", push.title)
        assertEquals("Your appointment at Barbershop on $whenText is confirmed", push.body)
    }

    @Test
    fun `should render Ukrainian push content`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("Запис підтверджено", push.title)
        assertEquals("Ваш запис до Barbershop на $whenText підтверджено", push.body)
    }

    @Test
    fun `should render English email content including address and price`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val email = event.notification.email(Language.EN)

        then()
        assertTrue(email.subject.contains("Barbershop"))
        assertTrue(email.body.contains(event.address))
        assertTrue(email.body.contains(event.price))
        assertTrue(email.subject.contains("is confirmed"))
    }

    @Test
    fun `should render Ukrainian email content including address and price`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val email = event.notification.email(Language.UK)

        then()
        assertTrue(email.subject.contains("Barbershop"))
        assertTrue(email.body.contains(event.address))
        assertTrue(email.body.contains(event.price))
        assertTrue(email.subject.contains("підтверджено"))
    }

    @Test
    fun `should render English text content`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("Your appointment at Barbershop on $whenText is confirmed.", text.text)
    }

    @Test
    fun `should render Ukrainian text content`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val text = event.notification.text(Language.UK)

        then()
        assertEquals("Ваш запис до Barbershop на $whenText підтверджено.", text.text)
    }
}
