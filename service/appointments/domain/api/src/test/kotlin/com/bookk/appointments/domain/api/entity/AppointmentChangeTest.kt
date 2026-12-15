package com.bookk.appointments.domain.api.entity

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class AppointmentChangeTest {

    private val now = Instant.fromEpochMilliseconds(1_000_000)
    private val haircut = ServiceSnapshot.stub(name = "Haircut")
    private val beard = ServiceSnapshot.stub(name = "Beard")

    private fun withServices(vararg services: ServiceSnapshot): Appointment {
        return Appointment.stub().copy(services = services.toList())
    }

    @Test
    fun `should count a scheduled appointment that has not started as upcoming`() = runUnitTest {
        given()
        val appointment = Appointment.stub(date = now + 1.minutes)

        whenn()
        val upcoming = appointment.isUpcoming(now)

        then()
        assertTrue(upcoming)
    }

    @Test
    fun `should not count a scheduled appointment starting exactly now as upcoming`() = runUnitTest {
        given()
        val appointment = Appointment.stub(date = now)

        whenn()
        val upcoming = appointment.isUpcoming(now)

        then()
        assertFalse(upcoming)
    }

    @Test
    fun `should not count a resolved appointment as upcoming even before its start`() = runUnitTest {
        given()
        val resolved = listOf(AppointmentStatus.COMPLETED, AppointmentStatus.NO_SHOW, AppointmentStatus.CANCELLED)
            .map { Appointment.stub(date = now + 1.minutes, status = it) }

        whenn()
        val upcoming = resolved.map { it.isUpcoming(now) }

        then()
        assertTrue(upcoming.none { it })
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
}
