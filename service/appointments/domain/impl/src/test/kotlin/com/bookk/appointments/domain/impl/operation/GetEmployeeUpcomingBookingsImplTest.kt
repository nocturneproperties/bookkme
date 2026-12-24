package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.appointments.client.api.employee.EmployeeUpcomingBookings
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetEmployeeUpcomingBookingsImplTest {

    private class SutFixture {
        val appointmentDataSource = mockk<AppointmentDataSource>()
        val requestDataSource = mockk<AppointmentRequestDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = GetEmployeeUpcomingBookingsImpl(appointmentDataSource, requestDataSource, transactionManager)
        val businessId = Uuid.random()
        val employeeId = Uuid.random()
    }

    @Test
    fun `should count the employee's upcoming appointments and pending requests in the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentDataSource.countUpcomingOfEmployee(businessId, employeeId, any()) } returns 3
            coEvery { requestDataSource.countPendingOfEmployee(businessId, employeeId, any()) } returns 2
        }

        whenn()
        val result = fixture.sut(fixture.businessId, fixture.employeeId)

        then()
        assertEquals(EmployeeUpcomingBookings(appointments = 3, requests = 2), result.getOrNull())
    }

    @Test
    fun `should count only bookings that start after now`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointmentsAfter = slot<Instant>()
        val requestsAfter = slot<Instant>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery {
                appointmentDataSource.countUpcomingOfEmployee(businessId, employeeId, capture(appointmentsAfter))
            } returns 0
            coEvery {
                requestDataSource.countPendingOfEmployee(businessId, employeeId, capture(requestsAfter))
            } returns 0
        }
        val before = Clock.System.now()

        whenn()
        fixture.sut(fixture.businessId, fixture.employeeId)

        then()
        val after = Clock.System.now()
        assertTrue(appointmentsAfter.captured in before..after)
        assertEquals(appointmentsAfter.captured, requestsAfter.captured)
    }

    @Test
    fun `should fail when the bookings can't be read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentDataSource.countUpcomingOfEmployee(any(), any(), any()) } throws
                Error.UnknownError(IllegalStateException("database unreachable"))
        }

        whenn()
        val result = fixture.sut(fixture.businessId, fixture.employeeId)

        then()
        assertTrue(result.exceptionOrNull() is Error.UnknownError)
    }
}
