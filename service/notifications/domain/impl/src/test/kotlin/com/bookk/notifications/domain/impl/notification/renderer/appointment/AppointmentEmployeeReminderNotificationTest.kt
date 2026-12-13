package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.entity.CommunicationChannel
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentEmployeeReminderNotificationTest {

    private val appointmentId = Uuid.parse("0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44")
    private val businessId = Uuid.parse("5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d")

    private fun event(serviceNames: List<String> = listOf("Haircut", "Beard trim")) = AppointmentEvent.EmployeeReminder(
        employeeUserId = Uuid.random(),
        appointmentId = appointmentId,
        businessId = businessId,
        from = Instant.parse("2027-03-11T14:30:00Z"),
        to = Instant.parse("2027-03-11T15:00:00Z"),
        timeZone = TimeZone.of("Europe/Kyiv"),
        businessName = "Barbershop",
        serviceNames = serviceNames,
    )

    @Test
    fun `should be an employee reminder that prefers push and Telegram over email`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val notification = event.notification

        then()
        assertEquals(NotificationType.BUSINESS_REMINDER, notification.type)
        assertEquals(
            setOf(CommunicationChannel.PUSH_NOTIFICATIONS, CommunicationChannel.TELEGRAM),
            notification.priorityChannels,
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
                "type" to "appointment.employee_reminder",
                "appointmentId" to appointmentId.toString(),
                "businessId" to businessId.toString(),
            ),
            subject?.data,
        )
    }

    @Test
    fun `should render the start time in the business time zone with the services in English`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("Your next appointment starts soon", push.title)
        assertEquals("Haircut, Beard trim at Barbershop at 4:30 PM", push.body)
    }

    @Test
    fun `should render the push without services in Ukrainian`() = runUnitTest {
        given()
        val event = event(serviceNames = emptyList())

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("Наступний запис вже скоро", push.title)
        assertEquals("Запис у Barbershop о 16:30", push.body)
    }

    @Test
    fun `should render Polish Telegram text`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val text = event.notification.text(Language.PL)

        then()
        assertEquals("Twoja następna wizyta już wkrótce: Haircut, Beard trim w Barbershop o 16:30.", text.text)
    }

    @Test
    fun `should render the email with the services in English`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val email = event.notification.email(Language.EN)

        then()
        assertEquals("Your next appointment at Barbershop starts soon", email.subject)
        assertEquals(
            "Your next appointment starts soon: Haircut, Beard trim at Barbershop at 4:30 PM.",
            email.body,
        )
    }

    @Test
    fun `should render the email without services in Ukrainian`() = runUnitTest {
        given()
        val event = event(serviceNames = emptyList())

        whenn()
        val email = event.notification.email(Language.UK)

        then()
        assertEquals("Ваш наступний запис у Barbershop вже скоро", email.subject)
        assertEquals("Ваш наступний запис у Barbershop вже скоро, о 16:30.", email.body)
    }
}
