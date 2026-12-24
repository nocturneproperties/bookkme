package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class AppointmentLeftWithoutEmployeeNotificationTest {

    private fun event(appointmentCount: Int = 3, requestCount: Int = 1): AppointmentEvent.LeftWithoutEmployee {
        return AppointmentEvent.LeftWithoutEmployee(
            recipientUserId = Uuid.random(),
            businessId = Uuid.parse("5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d"),
            businessName = "Barbershop",
            employeeId = Uuid.parse("0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44"),
            appointmentCount = appointmentCount,
            requestCount = requestCount,
        )
    }

    @Test
    fun `should identify the push by the employee who left`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("employee:0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44", subject?.key)
        assertEquals(
            mapOf(
                "type" to "appointment.left_without_employee",
                "businessId" to "5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d",
                "employeeId" to "0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44",
            ),
            subject?.data,
        )
    }

    @Test
    fun `should be a business appointment notification allowed on every channel`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val notification = event.notification

        then()
        assertEquals(NotificationType.BUSINESS_APPOINTMENT, notification.type)
        assertTrue(notification.priorityChannels.isEmpty())
    }

    @Test
    fun `should render English push content counting what has no employee`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("Appointments without an employee", push.title)
        assertEquals(
            "An employee of Barbershop deleted their account. 3 appointments and 1 request now have no employee.",
            push.body,
        )
    }

    @Test
    fun `should render English push content for one appointment and no requests`() = runUnitTest {
        given()
        val event = event(appointmentCount = 1, requestCount = 0)

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals(
            "An employee of Barbershop deleted their account. 1 appointment now has no employee.",
            push.body,
        )
    }

    @Test
    fun `should render English push content for requests only`() = runUnitTest {
        given()
        val event = event(appointmentCount = 0, requestCount = 2)

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals(
            "An employee of Barbershop deleted their account. 2 requests now have no employee.",
            push.body,
        )
    }

    @Test
    fun `should render Ukrainian push content counting what has no employee`() = runUnitTest {
        given()
        val event = event(appointmentCount = 5, requestCount = 2)

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("Записи без працівника", push.title)
        assertEquals(
            "Працівник Barbershop видалив свій акаунт. 5 записів і 2 запити тепер без працівника.",
            push.body,
        )
    }

    @Test
    fun `should render English email asking to contact the clients`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val email = event.notification.email(Language.EN)

        then()
        assertEquals("Appointments at Barbershop need an employee", email.subject)
        assertEquals(
            "An employee of Barbershop deleted their account. 3 appointments and 1 request now have no employee. " +
                "Contact each client to agree what happens next, then give it to another employee or cancel it.",
            email.body,
        )
    }

    @Test
    fun `should render Ukrainian text asking to contact the clients`() = runUnitTest {
        given()
        val event = event(appointmentCount = 1, requestCount = 0)

        whenn()
        val text = event.notification.text(Language.UK)

        then()
        assertEquals(
            "Працівник Barbershop видалив свій акаунт. 1 запис тепер без працівника. " +
                "Зв'яжіться з кожним клієнтом, домовтеся, що робити далі, і передайте запис іншому працівнику " +
                "або скасуйте його.",
            text.text,
        )
    }
}
