package com.bookk.notifications.domain.impl.notification.renderer.employee

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.server.business.client.api.event.BusinessEvent
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class EmployeeDepartureNotificationTest {

    private val businessId = Uuid.parse("5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d")
    private val employeeId = Uuid.parse("0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44")

    private fun leaving(): BusinessEvent.EmployeeLeaving {
        return BusinessEvent.EmployeeLeaving(
            recipientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            employeeId = employeeId,
            employeeName = "Olena Koval",
            businessId = businessId,
            businessName = "Barbershop",
            leavesAt = Instant.parse("2030-01-08T08:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
        )
    }

    private fun staying(): BusinessEvent.EmployeeStaying {
        return BusinessEvent.EmployeeStaying(
            recipientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            employeeId = employeeId,
            employeeName = "Olena Koval",
            businessId = businessId,
            businessName = "Barbershop",
        )
    }

    @Test
    fun `should identify both pushes by the employee`() = runUnitTest {
        given()
        val leaving = leaving()
        val staying = staying()

        whenn()
        val leavingSubject = leaving.notification.push(Language.EN).subject
        val stayingSubject = staying.notification.push(Language.EN).subject

        then()
        assertEquals("employee:0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44", leavingSubject?.key)
        assertEquals(
            mapOf(
                "type" to "employee.leaving",
                "businessId" to "5f1d2a3b-8c4e-4f6a-9b7d-1e2f3a4b5c6d",
                "employeeId" to "0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44",
            ),
            leavingSubject?.data,
        )
        assertEquals("employee:0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44", stayingSubject?.key)
        assertEquals("employee.staying", stayingSubject?.data?.get("type"))
    }

    @Test
    fun `should be business appointment notifications allowed on every channel`() = runUnitTest {
        given()
        val leaving = leaving()
        val staying = staying()

        whenn()
        val notifications = listOf(leaving.notification, staying.notification)

        then()
        assertEquals(
            listOf(NotificationType.BUSINESS_APPOINTMENT, NotificationType.BUSINESS_APPOINTMENT),
            notifications.map {
                it.type
            },
        )
        assertTrue(notifications.all { it.priorityChannels.isEmpty() })
    }

    @Test
    fun `should render the English leaving push with the date in the business time zone`() = runUnitTest {
        given()
        val event = leaving()

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("An employee is leaving", push.title)
        assertEquals(
            "Olena Koval is leaving Barbershop on Jan 8, 2030 10:00 AM. " +
                "Give their appointments and requests to other employees before then.",
            push.body,
        )
    }

    @Test
    fun `should render the English leaving email`() = runUnitTest {
        given()
        val event = leaving()

        whenn()
        val email = event.notification.email(Language.EN)

        then()
        assertEquals("Olena Koval is leaving Barbershop", email.subject)
        assertTrue(email.body.contains("Jan 8, 2030 10:00 AM"))
        assertTrue(email.body.contains("Clients can no longer book them."))
    }

    @Test
    fun `should render the Ukrainian leaving push`() = runUnitTest {
        given()
        val event = leaving()

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("Працівник залишає команду", push.title)
        assertEquals(
            "Olena Koval залишить Barbershop 8 січня 2030 р., 10:00. " +
                "До того передайте записи й запити цього працівника іншим працівникам.",
            push.body,
        )
    }

    @Test
    fun `should render the English staying push, email and text`() = runUnitTest {
        given()
        val event = staying()

        whenn()
        val notification = event.notification

        then()
        assertEquals("An employee is staying", notification.push(Language.EN).title)
        assertEquals(
            "Olena Koval is staying at Barbershop and can be booked again.",
            notification.push(Language.EN).body,
        )
        assertEquals("Olena Koval is staying at Barbershop", notification.email(Language.EN).subject)
        assertEquals(
            "Olena Koval cancelled the deletion of their account and stays at Barbershop. Clients can book them again.",
            notification.text(Language.EN).text,
        )
    }

    @Test
    fun `should render the Polish staying push`() = runUnitTest {
        given()
        val event = staying()

        whenn()
        val push = event.notification.push(Language.PL)

        then()
        assertEquals("Pracownik zostaje", push.title)
        assertEquals("Olena Koval zostaje w firmie Barbershop i znów można się do tej osoby umawiać.", push.body)
    }
}
