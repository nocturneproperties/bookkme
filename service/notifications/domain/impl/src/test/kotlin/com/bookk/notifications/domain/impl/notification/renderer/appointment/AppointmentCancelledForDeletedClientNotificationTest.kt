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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentCancelledForDeletedClientNotificationTest {

    private fun event(
        appointmentId: Uuid? = Uuid.random(),
        businessId: Uuid? = Uuid.random(),
    ) = AppointmentEvent.CancelledForDeletedClient(
        employeeUserId = Uuid.random(),
        from = Instant.parse("2026-03-05T14:30:00Z"),
        to = Instant.parse("2026-03-05T15:00:00Z"),
        timeZone = TimeZone.UTC,
        businessName = "Barbershop",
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
                "type" to "appointment.cancelled_for_deleted_client",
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
    fun `should be an appointment notification`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val type = event.notification.type

        then()
        assertEquals(NotificationType.BUSINESS_APPOINTMENT, type)
    }

    @Test
    fun `should render English push content telling the employee the slot is free`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("Appointment cancelled", push.title)
        assertEquals(
            "A client deleted their account, so the appointment at Barbershop on $whenText was cancelled",
            push.body,
        )
    }

    @Test
    fun `should render Ukrainian push content telling the employee the slot is free`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("Запис скасовано", push.title)
        assertEquals("Клієнт видалив свій акаунт, тож запис до Barbershop на $whenText скасовано", push.body)
    }

    @Test
    fun `should render English email content telling the employee the time is free again`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val email = event.notification.email(Language.EN)

        then()
        assertEquals("Appointment at Barbershop cancelled", email.subject)
        assertEquals(
            "A client deleted their account, so the appointment at Barbershop on $whenText was cancelled. The time is free again.",
            email.body,
        )
    }

    @Test
    fun `should render Ukrainian email content telling the employee the time is free again`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val email = event.notification.email(Language.UK)

        then()
        assertEquals("Запис до Barbershop скасовано", email.subject)
        assertEquals(
            "Клієнт видалив свій акаунт, тож запис до Barbershop на $whenText скасовано. Цей час знову вільний.",
            email.body,
        )
    }

    @Test
    fun `should render English text content telling the employee the time is free again`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val text = event.notification.text(Language.EN)

        then()
        assertEquals(
            "A client deleted their account, so the appointment at Barbershop on $whenText was cancelled. The time is free again.",
            text.text,
        )
    }

    @Test
    fun `should render Ukrainian text content telling the employee the time is free again`() = runUnitTest {
        given()
        val event = event()
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val text = event.notification.text(Language.UK)

        then()
        assertEquals(
            "Клієнт видалив свій акаунт, тож запис до Barbershop на $whenText скасовано. Цей час знову вільний.",
            text.text,
        )
    }
}
