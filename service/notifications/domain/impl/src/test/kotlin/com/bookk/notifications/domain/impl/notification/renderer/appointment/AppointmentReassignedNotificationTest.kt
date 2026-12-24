package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalized
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.appointments.client.api.event.ReassignmentRole
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentReassignedNotificationTest {

    private val appointmentId = Uuid.parse("0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44")
    private val businessId = Uuid.parse("5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d")

    private fun event(
        role: ReassignmentRole,
        serviceNames: List<String> = listOf(
            "Haircut",
        ),
    ): AppointmentEvent.Reassigned {
        return AppointmentEvent.Reassigned(
            recipientUserId = Uuid.random(),
            role = role,
            appointmentId = appointmentId,
            businessId = businessId,
            from = Instant.parse("2027-03-11T14:30:00Z"),
            to = Instant.parse("2027-03-11T15:00:00Z"),
            timeZone = TimeZone.UTC,
            businessName = "Barbershop",
            serviceNames = serviceNames,
        )
    }

    @Test
    fun `should send the client a personal appointment notification on every channel`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.CLIENT)

        whenn()
        val notification = event.notification

        then()
        assertEquals(NotificationType.PERSONAL_APPOINTMENT, notification.type)
        assertTrue(notification.priorityChannels.isEmpty())
    }

    @Test
    fun `should send the new employee a business appointment notification on every channel`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.EMPLOYEE)

        whenn()
        val notification = event.notification

        then()
        assertEquals(NotificationType.BUSINESS_APPOINTMENT, notification.type)
        assertTrue(notification.priorityChannels.isEmpty())
    }

    @Test
    fun `should open the appointment when the client taps the push`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.CLIENT)

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("appointment:$appointmentId", subject?.key)
        assertEquals(
            mapOf(
                "type" to "appointment.reassigned",
                "appointmentId" to appointmentId.toString(),
                "businessId" to businessId.toString(),
            ),
            subject?.data,
        )
    }

    @Test
    fun `should open the appointment when the new employee taps the push`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.EMPLOYEE)

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("appointment:$appointmentId", subject?.key)
        assertEquals(
            mapOf(
                "type" to "appointment.assigned",
                "appointmentId" to appointmentId.toString(),
                "businessId" to businessId.toString(),
            ),
            subject?.data,
        )
    }

    @Test
    fun `should tell the client in English that another specialist has the appointment`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.CLIENT)
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)
        val email = event.notification.email(Language.EN)
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("Your appointment has a new specialist", push.title)
        assertEquals("Your appointment (Haircut) at Barbershop on $whenText is now with another specialist", push.body)
        assertEquals("Your appointment at Barbershop has a new specialist", email.subject)
        assertEquals(
            "Your appointment (Haircut) at Barbershop on $whenText is now with another specialist.",
            email.body,
        )
        assertEquals(email.body, text.text)
    }

    @Test
    fun `should tell the client in Ukrainian without services`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.CLIENT, serviceNames = emptyList())
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val push = event.notification.push(Language.UK)
        val email = event.notification.email(Language.UK)

        then()
        assertEquals("У вашого запису новий фахівець", push.title)
        assertEquals("Ваш запис у Barbershop — $whenText тепер в іншого фахівця", push.body)
        assertEquals("У вашого запису в Barbershop новий фахівець", email.subject)
        assertEquals("Ваш запис у Barbershop — $whenText тепер в іншого фахівця.", email.body)
    }

    @Test
    fun `should tell the client in Polish`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.CLIENT)
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val push = event.notification.push(Language.PL)
        val text = event.notification.text(Language.PL)

        then()
        assertEquals("Twoja wizyta ma nowego specjalistę", push.title)
        assertEquals("Twoja wizyta (Haircut) w Barbershop — $whenText jest teraz u innego specjalisty", push.body)
        assertEquals("Twoja wizyta (Haircut) w Barbershop — $whenText jest teraz u innego specjalisty.", text.text)
    }

    @Test
    fun `should tell the new employee in English about the appointment`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.EMPLOYEE)
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)
        val email = event.notification.email(Language.EN)
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("You have a new appointment", push.title)
        assertEquals("Haircut at Barbershop on $whenText", push.body)
        assertEquals("New appointment at Barbershop", email.subject)
        assertEquals("You were given an appointment: Haircut at Barbershop on $whenText.", email.body)
        assertEquals(email.body, text.text)
    }

    @Test
    fun `should tell the new employee in Ukrainian without services`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.EMPLOYEE, serviceNames = emptyList())
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val push = event.notification.push(Language.UK)
        val email = event.notification.email(Language.UK)

        then()
        assertEquals("У вас новий запис", push.title)
        assertEquals("Запис у Barbershop — $whenText", push.body)
        assertEquals("Новий запис у Barbershop", email.subject)
        assertEquals("Вам передали запис у Barbershop — $whenText.", email.body)
    }

    @Test
    fun `should tell the new employee in Polish`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.EMPLOYEE)
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val push = event.notification.push(Language.PL)
        val text = event.notification.text(Language.PL)

        then()
        assertEquals("Masz nową wizytę", push.title)
        assertEquals("Haircut w Barbershop — $whenText", push.body)
        assertEquals("Przekazano Ci wizytę: Haircut w Barbershop — $whenText.", text.text)
    }

    @Test
    fun `should send the previous employee a business appointment notification on every channel`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.PREVIOUS_EMPLOYEE)

        whenn()
        val notification = event.notification

        then()
        assertEquals(NotificationType.BUSINESS_APPOINTMENT, notification.type)
        assertTrue(notification.priorityChannels.isEmpty())
    }

    @Test
    fun `should open the appointment when the previous employee taps the push`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.PREVIOUS_EMPLOYEE)

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("appointment:$appointmentId", subject?.key)
        assertEquals("appointment.unassigned", subject?.data?.get("type"))
    }

    @Test
    fun `should tell the previous employee in English that another employee has the appointment`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.PREVIOUS_EMPLOYEE)
        val whenText = event.from.formatLocalized(event.timeZone, Language.EN)

        whenn()
        val push = event.notification.push(Language.EN)
        val email = event.notification.email(Language.EN)
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("Appointment given to another employee", push.title)
        assertEquals("Your appointment (Haircut) at Barbershop on $whenText was given to another employee", push.body)
        assertEquals("Your appointment at Barbershop was given to another employee", email.subject)
        assertEquals(
            "Your appointment (Haircut) at Barbershop on $whenText was given to another employee.",
            email.body,
        )
        assertEquals(email.body, text.text)
    }

    @Test
    fun `should tell the previous employee in Ukrainian without services`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.PREVIOUS_EMPLOYEE, serviceNames = emptyList())
        val whenText = event.from.formatLocalized(event.timeZone, Language.UK)

        whenn()
        val push = event.notification.push(Language.UK)
        val email = event.notification.email(Language.UK)

        then()
        assertEquals("Запис передали іншому працівнику", push.title)
        assertEquals("Ваш запис у Barbershop — $whenText передали іншому працівнику", push.body)
        assertEquals("Ваш запис у Barbershop передали іншому працівнику", email.subject)
        assertEquals("Ваш запис у Barbershop — $whenText передали іншому працівнику.", email.body)
    }

    @Test
    fun `should tell the previous employee in Polish`() = runUnitTest {
        given()
        val event = event(ReassignmentRole.PREVIOUS_EMPLOYEE)
        val whenText = event.from.formatLocalized(event.timeZone, Language.PL)

        whenn()
        val push = event.notification.push(Language.PL)
        val text = event.notification.text(Language.PL)

        then()
        assertEquals("Wizyta przekazana innemu pracownikowi", push.title)
        assertEquals("Twoją wizytę (Haircut) w Barbershop — $whenText przekazano innemu pracownikowi", push.body)
        assertEquals("Twoją wizytę (Haircut) w Barbershop — $whenText przekazano innemu pracownikowi.", text.text)
    }
}
