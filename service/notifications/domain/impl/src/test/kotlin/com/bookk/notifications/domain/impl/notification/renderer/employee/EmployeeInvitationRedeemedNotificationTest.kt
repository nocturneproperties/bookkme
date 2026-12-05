package com.bookk.notifications.domain.impl.notification.renderer.employee

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.server.business.client.api.event.BusinessEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class EmployeeInvitationRedeemedNotificationTest {

    private fun event(employeeId: Uuid? = Uuid.random()) = BusinessEvent.EmployeeInvitationRedeemed(
        inviterUserId = Uuid.random(),
        employeeUserId = Uuid.random(),
        employeeName = "Alice",
        businessId = Uuid.parse("5d1f3a2b-8c4e-4f6a-9b7d-1e2f3a4b5c6d"),
        businessName = "Barbershop",
        employeeId = employeeId,
    )

    @Test
    fun `should identify the push by the employee and the business`() = runUnitTest {
        given()
        val event = event(employeeId = Uuid.parse("0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44"))

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("employee:0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44", subject?.key)
        assertEquals(
            mapOf(
                "type" to "employee.invitation_redeemed",
                "businessId" to "5d1f3a2b-8c4e-4f6a-9b7d-1e2f3a4b5c6d",
                "employeeId" to "0c2b6c1e-6f3a-4d0e-9a52-7a1f0b6d8e44",
            ),
            subject?.data,
        )
    }

    @Test
    fun `should leave the push unidentified for an event without the employee id`() = runUnitTest {
        given()
        val event = event(employeeId = null)

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertNull(subject)
    }

    @Test
    fun `should be rendered as an employee notification type`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val type = event.notification.type

        then()
        assertEquals(NotificationType.EMPLOYEE, type)
    }

    @Test
    fun `should render English push content`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val push = event.notification.push(Language.EN)

        then()
        assertEquals("Invitation accepted", push.title)
        assertEquals("Alice accepted your invitation to join Barbershop", push.body)
    }

    @Test
    fun `should render Ukrainian push content`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val push = event.notification.push(Language.UK)

        then()
        assertEquals("Запрошення прийнято", push.title)
        assertEquals("Alice прийняв(ла) ваше запрошення приєднатися до Barbershop", push.body)
    }

    @Test
    fun `should render English email content`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val email = event.notification.email(Language.EN)

        then()
        assertEquals("Alice accepted your invitation", email.subject)
        assertTrue(email.body.contains("Alice"))
        assertTrue(email.body.contains("Barbershop"))
    }

    @Test
    fun `should render Ukrainian email content`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val email = event.notification.email(Language.UK)

        then()
        assertEquals("Alice прийняв(ла) ваше запрошення", email.subject)
        assertTrue(email.body.contains("Alice"))
        assertTrue(email.body.contains("Barbershop"))
    }

    @Test
    fun `should render English text content`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val text = event.notification.text(Language.EN)

        then()
        assertEquals("Alice accepted your invitation to join Barbershop.", text.text)
    }

    @Test
    fun `should render Ukrainian text content`() = runUnitTest {
        given()
        val event = event()

        whenn()
        val text = event.notification.text(Language.UK)

        then()
        assertEquals("Alice прийняв(ла) ваше запрошення приєднатися до Barbershop.", text.text)
    }
}
