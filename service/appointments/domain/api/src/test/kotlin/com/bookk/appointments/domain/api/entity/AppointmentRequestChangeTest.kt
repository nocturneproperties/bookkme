package com.bookk.appointments.domain.api.entity

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.hours

internal class AppointmentRequestChangeTest {

    private val haircut = ServiceSnapshot.stub(name = "Haircut")
    private val beard = ServiceSnapshot.stub(name = "Beard")

    private fun withServices(vararg services: ServiceSnapshot): AppointmentRequest {
        return AppointmentRequest.stub().copy(services = services.toList())
    }

    @Test
    fun `should not report differing services when the same services are listed in another order`() = runUnitTest {
        given()
        val stored = withServices(haircut, beard, haircut)
        val edited = withServices(beard, haircut, haircut)

        whenn()
        val changed = edited.servicesDifferFrom(stored)

        then()
        assertFalse(changed)
    }

    @Test
    fun `should report differing services when a service is booked once more`() = runUnitTest {
        given()
        val stored = withServices(haircut)
        val edited = withServices(haircut, haircut)

        whenn()
        val changed = edited.servicesDifferFrom(stored)

        then()
        assertTrue(changed)
    }

    @Test
    fun `should report differing services when a service is replaced`() = runUnitTest {
        given()
        val stored = withServices(haircut)
        val edited = withServices(beard)

        whenn()
        val changed = edited.servicesDifferFrom(stored)

        then()
        assertTrue(changed)
    }

    @Test
    fun `should not report a differing booking when only the order of services differs`() = runUnitTest {
        given()
        val stored = withServices(haircut, beard)
        val edited = stored.copy(services = listOf(beard, haircut))

        whenn()
        val changed = edited.bookingDiffersFrom(stored)

        then()
        assertFalse(changed)
    }

    @Test
    fun `should report a differing booking when the date changes`() = runUnitTest {
        given()
        val stored = withServices(haircut)
        val edited = stored.copy(date = stored.date + 1.hours)

        whenn()
        val changed = edited.bookingDiffersFrom(stored)

        then()
        assertTrue(changed)
    }

    @Test
    fun `should report a differing booking when the employee changes`() = runUnitTest {
        given()
        val stored = withServices(haircut)
        val edited = stored.copy(employee = EmployeeSnapshot.stub())

        whenn()
        val changed = edited.bookingDiffersFrom(stored)

        then()
        assertTrue(changed)
    }

    @Test
    fun `should report a differing booking when the services change`() = runUnitTest {
        given()
        val stored = withServices(haircut)
        val edited = stored.copy(services = listOf(beard))

        whenn()
        val changed = edited.bookingDiffersFrom(stored)

        then()
        assertTrue(changed)
    }
}
