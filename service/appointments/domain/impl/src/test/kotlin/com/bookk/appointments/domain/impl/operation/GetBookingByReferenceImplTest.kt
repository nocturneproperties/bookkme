package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.appointments.domain.api.entity.BookingByReference
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class GetBookingByReferenceImplTest {

    private class SutFixture {
        val appointmentDataSource = mockk<AppointmentDataSource>()
        val requestDataSource = mockk<AppointmentRequestDataSource>()
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val requestConflicts = mockk<RequestConflicts> {
            coEvery { attachTo(any<AppointmentRequest>()) } answers { firstArg() }
        }
        val transactionManager = mockk<TransactionManager>()
        val sut = GetBookingByReferenceImpl(
            appointmentDataSource,
            requestDataSource,
            appointmentPermissionDataSource,
            requestConflicts,
            transactionManager,
        )
    }

    @Test
    fun `should return the appointment and the request it was approved from`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val reference = 4_829_137
        val appointment = Appointment.stub(businessId = businessId, reference = reference)
        val request = AppointmentRequest.stub(businessId = businessId, reference = reference)
            .copy(status = AppointmentRequestStatus.APPROVED)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns VIEW
            coEvery { appointmentDataSource.getByReference(businessId, reference) } returns appointment
            coEvery { requestDataSource.getByReference(businessId, reference) } returns request
        }

        whenn()
        val result = fixture.sut(userId, businessId, reference)

        then()
        assertEquals(BookingByReference(listOf(appointment), listOf(request)), result.getOrThrow())
    }

    @Test
    fun `should return only the appointment when it was booked without a request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val reference = 4_829_137
        val appointment = Appointment.stub(businessId = businessId, reference = reference)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns VIEW
            coEvery { appointmentDataSource.getByReference(businessId, reference) } returns appointment
            coEvery { requestDataSource.getByReference(businessId, reference) } returns null
        }

        whenn()
        val result = fixture.sut(userId, businessId, reference)

        then()
        assertEquals(BookingByReference(listOf(appointment), emptyList()), result.getOrThrow())
    }

    @Test
    fun `should return only the request when it was never approved`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val reference = 4_829_137
        val request = AppointmentRequest.stub(businessId = businessId, reference = reference)
            .copy(status = AppointmentRequestStatus.DECLINED)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns VIEW
            coEvery { appointmentDataSource.getByReference(businessId, reference) } returns null
            coEvery { requestDataSource.getByReference(businessId, reference) } returns request
        }

        whenn()
        val result = fixture.sut(userId, businessId, reference)

        then()
        assertEquals(BookingByReference(emptyList(), listOf(request)), result.getOrThrow())
    }

    @Test
    fun `should return the request with the appointments blocking it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val reference = 4_829_137
        val request = AppointmentRequest.stub(businessId = businessId, reference = reference)
        val blocked = request.copy(conflicts = listOf(Appointment.stub(businessId = businessId)))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns VIEW
            coEvery { appointmentDataSource.getByReference(businessId, reference) } returns null
            coEvery { requestDataSource.getByReference(businessId, reference) } returns request
            coEvery { requestConflicts.attachTo(request) } returns blocked
        }

        whenn()
        val result = fixture.sut(userId, businessId, reference)

        then()
        assertEquals(BookingByReference(emptyList(), listOf(blocked)), result.getOrThrow())
    }

    @Test
    fun `should return not found when no booking of the business has the reference`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val reference = 4_829_137
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns VIEW
            coEvery { appointmentDataSource.getByReference(businessId, reference) } returns null
            coEvery { requestDataSource.getByReference(businessId, reference) } returns null
        }

        whenn()
        val result = fixture.sut(userId, businessId, reference)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should return not found for a reference outside seven digits without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(Uuid.random(), Uuid.random(), 999_999)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should deny the lookup to a caller without the view permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = false, update = true, delete = true)
        }

        whenn()
        val result = fixture.sut(userId, businessId, 4_829_137)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.getByReference(any(), any()) }
        coVerify(exactly = 0) { fixture.requestDataSource.getByReference(any(), any()) }
    }

    @Test
    fun `should return failure when the caller is a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } throws
                EmployeeAccessSuspended()
        }

        whenn()
        val result = fixture.sut(userId, businessId, 4_829_137)

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
    }

    private companion object {
        val VIEW = ResourcePermission(view = true, update = false, delete = false)
    }
}
