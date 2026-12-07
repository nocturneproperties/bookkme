package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.entity.CommunicationChannel
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentEmployeeDaySummaryNotificationTest {

    private val businessId = Uuid.parse("5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d")

    private fun event(count: Int = 3) = AppointmentEvent.EmployeeDaySummary(
        employeeUserId = Uuid.random(),
        businessId = businessId,
        businessName = "Barbershop",
        timeZone = TimeZone.of("Europe/Warsaw"),
        date = LocalDate(2027, 3, 11),
        appointmentCount = count,
        firstStart = Instant.parse("2027-03-11T08:00:00Z"),
    )

    @Test
    fun `should be a day summary that prefers push and Telegram over email`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val notification = event.notification

        then()
        assertEquals(NotificationType.BUSINESS_SCHEDULE, notification.type)
        assertEquals(
            setOf(CommunicationChannel.PUSH_NOTIFICATIONS, CommunicationChannel.TELEGRAM),
            notification.priorityChannels,
        )
    }

    @Test
    fun `should open the business's schedule of that day when the push is tapped`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("appointment_day:$businessId:2027-03-11", subject?.key)
        assertEquals(
            mapOf(
                "type" to "appointment.employee_day_summary",
                "businessId" to businessId.toString(),
                "date" to "2027-03-11",
            ),
            subject?.data,
        )
    }

    @Test
    fun `should render one appointment in English`() = runUnitTest {
        given()
        val event = event(count = 1)

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("Your day tomorrow", push.title)
        assertEquals("1 appointment at Barbershop at 9:00 AM", push.body)
    }

    @Test
    fun `should render several appointments in English`() = runUnitTest {
        given()
        val event = event(count = 3)

        whenn()
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("Your day tomorrow: 3 appointments at Barbershop, the first at 9:00 AM.", text.text)
    }

    @Test
    fun `should render a few appointments in Ukrainian`() = runUnitTest {
        given()
        val event = event(count = 3)

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("Ваш день завтра", push.title)
        assertEquals("3 записи у Barbershop, перший о 09:00", push.body)
    }

    @Test
    fun `should say the first appointment for twenty-one appointments in Ukrainian`() = runUnitTest {
        given()
        val event = event(count = 21)

        whenn()
        val text = event.notification.text(Language.UK)

        then()
        assertEquals("Ваш день завтра: 21 запис у Barbershop, перший о 09:00.", text.text)
    }

    @Test
    fun `should render one appointment in Ukrainian`() = runUnitTest {
        given()
        val event = event(count = 1)

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("1 запис у Barbershop о 09:00", push.body)
    }

    @Test
    fun `should render many appointments in Polish`() = runUnitTest {
        given()
        val event = event(count = 5)

        whenn()
        val push = event.notification.push(Language.PL)

        then()
        assertEquals("Twój jutrzejszy dzień", push.title)
        assertEquals("5 wizyt w Barbershop, pierwsza o 09:00", push.body)
    }

    @Test
    fun `should render the email in English`() = runUnitTest {
        given()
        val event = event(count = 3)

        whenn()
        val email = event.notification.email(Language.EN)

        then()
        assertEquals("Your day tomorrow at Barbershop", email.subject)
        assertEquals("Your day tomorrow: 3 appointments at Barbershop, the first at 9:00 AM.", email.body)
    }

    @Test
    fun `should render the email in Polish`() = runUnitTest {
        given()
        val event = event(count = 1)

        whenn()
        val email = event.notification.email(Language.PL)

        then()
        assertEquals("Twój jutrzejszy dzień w Barbershop", email.subject)
        assertEquals("Twój jutrzejszy dzień: 1 wizyta w Barbershop o 09:00.", email.body)
    }
}
