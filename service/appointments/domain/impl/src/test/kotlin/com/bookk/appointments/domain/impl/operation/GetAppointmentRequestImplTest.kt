package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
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

internal class GetAppointmentRequestImplTest {

    private class SutFixture {
        val requestDataSource = mockk<AppointmentRequestDataSource>()
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val requestConflicts = mockk<RequestConflicts> {
            coEvery { attachTo(any<AppointmentRequest>()) } answers { firstArg() }
        }
        val transactionManager = mockk<TransactionManager>()
        val sut = GetAppointmentRequestImpl(
            requestDataSource,
            appointmentPermissionDataSource,
            requestConflicts,
            transactionManager,
        )
    }

    @Test
    fun `should return the request when the caller has the view permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val request = AppointmentRequest.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(request.id) } returns request
            coEvery { appointmentPermissionDataSource.getPermission(userId, request.businessId) } returns
                ResourcePermission(view = true, update = false, delete = false)
        }

        whenn()
        val result = fixture.sut(userId, request.id)

        then()
        assertEquals(request, result.getOrThrow())
    }

    @Test
    fun `should return the request with the appointments blocking it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val request = AppointmentRequest.stub()
        val blocked = request.copy(conflicts = listOf(Appointment.stub()))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(request.id) } returns request
            coEvery { appointmentPermissionDataSource.getPermission(userId, request.businessId) } returns
                ResourcePermission(view = true, update = false, delete = false)
            coEvery { requestConflicts.attachTo(request) } returns blocked
        }

        whenn()
        val result = fixture.sut(userId, request.id)

        then()
        assertEquals(blocked, result.getOrThrow())
    }

    @Test
    fun `should return a request in any status`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val request = AppointmentRequest.stub().copy(status = AppointmentRequestStatus.DECLINED)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(request.id) } returns request
            coEvery { appointmentPermissionDataSource.getPermission(userId, request.businessId) } returns
                ResourcePermission(view = true, update = false, delete = false)
        }

        whenn()
        val result = fixture.sut(userId, request.id)

        then()
        assertEquals(request, result.getOrThrow())
    }

    @Test
    fun `should return the request to the employee it is assigned to`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val request = AppointmentRequest.stub(employee = EmployeeSnapshot.stub(userId = userId))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(request.id) } returns request
            coEvery { appointmentPermissionDataSource.getPermission(userId, request.businessId) } returns
                ResourcePermission(view = true, update = false, delete = false)
        }

        whenn()
        val result = fixture.sut(userId, request.id)

        then()
        assertEquals(request, result.getOrThrow())
    }

    @Test
    fun `should deny the request to a caller with no grant in its business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val request = AppointmentRequest.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(request.id) } returns request
            coEvery { appointmentPermissionDataSource.getPermission(userId, request.businessId) } returns
                ResourcePermission.NONE
        }

        whenn()
        val result = fixture.sut(userId, request.id)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
    }

    @Test
    fun `should deny the request to the client who made it without a grant in the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = AppointmentRequest.stub()
        val clientUserId = request.initiatorUserId
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(request.id) } returns request
            coEvery { appointmentPermissionDataSource.getPermission(clientUserId, request.businessId) } returns
                ResourcePermission.NONE
        }

        whenn()
        val result = fixture.sut(clientUserId, request.id)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
    }

    @Test
    fun `should deny the request to a caller with update and delete but no view permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val request = AppointmentRequest.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(request.id) } returns request
            coEvery { appointmentPermissionDataSource.getPermission(userId, request.businessId) } returns
                ResourcePermission(view = false, update = true, delete = true)
        }

        whenn()
        val result = fixture.sut(userId, request.id)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
    }

    @Test
    fun `should return failure when the caller is a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val request = AppointmentRequest.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(request.id) } returns request
            coEvery { appointmentPermissionDataSource.getPermission(userId, request.businessId) } throws
                EmployeeAccessSuspended()
        }

        whenn()
        val result = fixture.sut(userId, request.id)

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
    }

    @Test
    fun `should return not found when the request does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val requestId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(requestId) } returns null
        }

        whenn()
        val result = fixture.sut(userId, requestId)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.appointmentPermissionDataSource.getPermission(any(), any()) }
    }
}
