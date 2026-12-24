package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.core.test.TestClock
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class RequestConflictsTest {

    private class SutFixture {
        val appointmentDataSource = mockk<AppointmentDataSource>()
        val settingsDataSource = mockk<AppointmentSettingsDataSource>()
        val clock = TestClock(Instant.parse("2030-06-03T08:00:00Z"))
        val sut = RequestConflicts(appointmentDataSource, settingsDataSource, clock)
        val businessId = Uuid.random()
        val employee = EmployeeSnapshot.stub()
        val morning = Instant.parse("2030-06-03T10:00:00Z")

        fun givenScheduled(vararg appointments: Appointment, breakInMinutes: Int = 0) {
            coEvery { settingsDataSource.get(businessId) } returns
                AppointmentSettings.stub(businessId).copy(inBetweenBreakInMinutes = breakInMinutes)
            coEvery { appointmentDataSource.getBlocking(businessId, any(), any()) } returns appointments.toList()
        }

        fun request(at: Instant, of: EmployeeSnapshot = employee): AppointmentRequest {
            return AppointmentRequest.stub(businessId = businessId, date = at, employee = of)
        }

        fun appointment(at: Instant, of: EmployeeSnapshot = employee): Appointment {
            return Appointment.stub(businessId = businessId, date = at).copy(employee = of)
        }
    }

    @Test
    fun `should attach to each request the appointments of its employee that block it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val otherEmployee = EmployeeSnapshot.stub()
        val first = fixture.request(fixture.morning)
        val second = fixture.request(fixture.morning + 20.minutes)
        val free = fixture.request(fixture.morning + 5.hours)
        val ofOther = fixture.request(fixture.morning + 2.hours, of = otherEmployee)
        val blockingBoth = fixture.appointment(fixture.morning + 25.minutes)
        val blockingOther = fixture.appointment(fixture.morning + 130.minutes, of = otherEmployee)
        fixture.givenScheduled(blockingBoth, blockingOther)

        whenn()
        val result = fixture.sut.attachTo(fixture.businessId, listOf(first, second, free, ofOther))

        then()
        val expected = listOf(
            first.copy(conflicts = listOf(blockingBoth)),
            second.copy(conflicts = listOf(blockingBoth)),
            free,
            ofOther.copy(conflicts = listOf(blockingOther)),
        )
        assertEquals(expected, result)
        coVerify(exactly = 1) { fixture.appointmentDataSource.getBlocking(any(), any(), any()) }
    }

    @Test
    fun `should count an appointment within the business's break as blocking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = fixture.request(fixture.morning)
        val withinBreak = fixture.appointment(fixture.morning + 40.minutes)
        val afterBreak = fixture.appointment(fixture.morning + 45.minutes)
        fixture.givenScheduled(withinBreak, afterBreak, breakInMinutes = 15)

        whenn()
        val result = fixture.sut.attachTo(fixture.businessId, listOf(request))

        then()
        assertEquals(listOf(withinBreak), result.single().conflicts)
        coVerify(exactly = 1) {
            fixture.appointmentDataSource.getBlocking(fixture.businessId, listOf(request), 15.minutes)
        }
    }

    @Test
    fun `should look for conflicts only of pending requests that end after now`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ended = fixture.request(fixture.clock.now - 30.minutes)
        val started = fixture.request(fixture.clock.now - 29.minutes)
        val declined = fixture.request(fixture.morning).copy(status = AppointmentRequestStatus.DECLINED)
        val duringEnded = fixture.appointment(ended.date)
        val duringDeclined = fixture.appointment(declined.date)
        fixture.givenScheduled(duringEnded, duringDeclined)

        whenn()
        val result = fixture.sut.attachTo(fixture.businessId, listOf(ended, started, declined))

        then()
        assertEquals(listOf(ended, started.copy(conflicts = listOf(duringEnded)), declined), result)
        coVerify(exactly = 1) {
            fixture.appointmentDataSource.getBlocking(fixture.businessId, listOf(started), 0.minutes)
        }
    }

    @Test
    fun `should read nothing when no request waits for an answer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val approved = fixture.request(fixture.morning).copy(status = AppointmentRequestStatus.APPROVED)

        whenn()
        val result = fixture.sut.attachTo(fixture.businessId, listOf(approved))

        then()
        assertEquals(listOf(approved), result)
        coVerify(exactly = 0) { fixture.settingsDataSource.get(any()) }
        coVerify(exactly = 0) { fixture.appointmentDataSource.getBlocking(any(), any(), any()) }
    }

    @Test
    fun `should leave the requests as they are when the business has no appointment settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = fixture.request(fixture.morning)
        coEvery { fixture.settingsDataSource.get(fixture.businessId) } returns null

        whenn()
        val result = fixture.sut.attachTo(fixture.businessId, listOf(request))

        then()
        assertEquals(listOf(request), result)
        coVerify(exactly = 0) { fixture.appointmentDataSource.getBlocking(any(), any(), any()) }
    }

    @Test
    fun `should attach the conflicts to a single request of its business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = fixture.request(fixture.morning)
        val blocking = fixture.appointment(fixture.morning)
        fixture.givenScheduled(blocking)

        whenn()
        val result = fixture.sut.attachTo(request)

        then()
        assertEquals(request.copy(conflicts = listOf(blocking)), result)
    }
}
