package com.bookk.appointments.domain.api.entity

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class AppointmentRequestChangeTest {

    private val haircut = ServiceSnapshot.stub(name = "Haircut")
    private val beard = ServiceSnapshot.stub(name = "Beard")

    private fun withServices(vararg services: ServiceSnapshot): AppointmentRequest {
        return AppointmentRequest.stub().copy(services = services.toList())
    }

    @Test
    fun `should not see other services when the same services are listed in another order`() = runUnitTest {
        given()
        val stored = withServices(haircut, beard, haircut)
        val edited = withServices(beard, haircut, haircut)

        whenn()
        val changed = edited.hasOtherServicesThan(stored)

        then()
        assertFalse(changed)
    }

    @Test
    fun `should see other services when a service is booked once more`() = runUnitTest {
        given()
        val stored = withServices(haircut)
        val edited = withServices(haircut, haircut)

        whenn()
        val changed = edited.hasOtherServicesThan(stored)

        then()
        assertTrue(changed)
    }

    @Test
    fun `should see other services when a service is replaced`() = runUnitTest {
        given()
        val stored = withServices(haircut)
        val edited = withServices(beard)

        whenn()
        val changed = edited.hasOtherServicesThan(stored)

        then()
        assertTrue(changed)
    }
}
