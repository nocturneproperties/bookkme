package com.bookk.business.domain.impl.operation.employee

import com.bookk.business.domain.api.business.entity.BusinessLimits
import com.bookk.business.domain.api.business.entity.BusinessPermissions
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.operation.SetEmployeeSuspension
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.LockedBusiness
import com.bookk.business.domain.datasource.RowLock
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.appointments.client.api.employee.EmployeeUpcomingBookings
import com.bookk.server.appointments.client.api.employee.GetEmployeeUpcomingBookings
import com.bookk.server.business.client.api.event.BusinessEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SetEmployeeSuspensionImplTest {

    private val requestUserId = Uuid.random()
    private val businessId = Uuid.random()

    private class SutFixture(requestUserId: Uuid, businessId: Uuid) {
        val employeeDataSource = mockk<EmployeeDataSource>()
        val businessDataSource = mockk<BusinessDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val getEmployeeUpcomingBookings = mockk<GetEmployeeUpcomingBookings>()
        val sut = SetEmployeeSuspensionImpl(
            employeeDataSource,
            businessDataSource,
            getEmployeeUpcomingBookings,
            transactionManager,
            eventProducer,
        )

        init {
            coEvery { getEmployeeUpcomingBookings(any(), any()) } returns
                Result.success(EmployeeUpcomingBookings.stub())
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns LockedBusiness.stub()
            coEvery { employeeDataSource.countActiveEmployees(businessId) } returns 0
            coEvery { businessDataSource.isOwner(any(), any()) } returns false
            coEvery { businessDataSource.isOwner(requestUserId, businessId) } returns true
        }
    }

    @Test
    fun `should refuse to reactivate an employee when the business already has its maximum of active staff`() =
        runUnitTest {
            given()
            val fixture = SutFixture(requestUserId, businessId)
            val employee = Employee.stub(businessId = businessId, suspendedAt = Instant.fromEpochMilliseconds(1))
            with(fixture) {
                transactionManager.mockTransaction()
                coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                    LockedBusiness.stub(limits = BusinessLimits.stub(maxEmployees = 3))
                coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
                coEvery { employeeDataSource.countActiveEmployees(businessId) } returns 3
            }

            whenn()
            val result = fixture.sut(requestUserId, businessId, employee.id, suspended = false)

            then()
            assertTrue(result.exceptionOrNull() is SetEmployeeSuspension.Error.EmployeesLimitReached)
            coVerify(exactly = 0) { fixture.employeeDataSource.setSuspendedAt(any(), any()) }
        }

    @Test
    fun `should suspend an employee of a business that is over its staff limit`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId)
        val suspended = employee.copy(suspendedAt = Instant.fromEpochMilliseconds(1))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                LockedBusiness.stub(limits = BusinessLimits.stub(maxEmployees = 3))
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { employeeDataSource.countActiveEmployees(businessId) } returns 5
            coEvery { employeeDataSource.setSuspendedAt(employee.id, any()) } returns suspended
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        assertEquals(suspended, result.getOrNull())
    }

    @Test
    fun `should lock the business before checking ownership and counting active staff`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId, suspendedAt = Instant.fromEpochMilliseconds(1))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { employeeDataSource.setSuspendedAt(employee.id, null) } returns employee.copy(suspendedAt = null)
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = false)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE)
            fixture.businessDataSource.isOwner(requestUserId, businessId)
            fixture.employeeDataSource.countActiveEmployees(businessId)
            fixture.employeeDataSource.setSuspendedAt(employee.id, null)
        }
    }

    @Test
    fun `should return not found when reinstating staff of a business that does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns null
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, Uuid.random(), suspended = false)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should suspend an active employee`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId)
        val suspended = employee.copy(suspendedAt = Instant.fromEpochMilliseconds(1))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { employeeDataSource.setSuspendedAt(employee.id, any()) } returns suspended
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        assertEquals(suspended, result.getOrNull())
        coVerify(exactly = 1) { fixture.employeeDataSource.setSuspendedAt(employee.id, match { it != null }) }
    }

    @Test
    fun `should publish the stored permissions flagged as suspended when the employee is suspended`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId, permissions = BusinessPermissions.FULL)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { employeeDataSource.setSuspendedAt(employee.id, any()) } returns
                employee.copy(suspendedAt = Instant.fromEpochMilliseconds(1))
        }

        whenn()
        fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        coVerify(exactly = 1) {
            fixture.eventProducer.send(
                match<BusinessEvent.EmployeePermissionsChanged> {
                    it.employeeUserId == employee.userId && it.businessId == businessId &&
                        it.permissions == BusinessPermissions.FULL &&
                        it.suspended && it.changedAt != null
                },
                any(),
            )
        }
    }

    @Test
    fun `should reinstate a suspended employee keeping the stored permissions`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(
            businessId = businessId,
            permissions = BusinessPermissions.VIEW_ONLY,
            suspendedAt = Instant.fromEpochMilliseconds(1),
        )
        val reinstated = employee.copy(suspendedAt = null)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { employeeDataSource.setSuspendedAt(employee.id, null) } returns reinstated
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = false)

        then()
        assertEquals(reinstated, result.getOrNull())
        coVerify(exactly = 1) { fixture.employeeDataSource.setSuspendedAt(employee.id, null) }
    }

    @Test
    fun `should publish the stored permissions when the employee is reinstated`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(
            businessId = businessId,
            permissions = BusinessPermissions.VIEW_ONLY,
            suspendedAt = Instant.fromEpochMilliseconds(1),
        )
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { employeeDataSource.setSuspendedAt(employee.id, null) } returns employee.copy(suspendedAt = null)
        }

        whenn()
        fixture.sut(requestUserId, businessId, employee.id, suspended = false)

        then()
        coVerify(exactly = 1) {
            fixture.eventProducer.send(
                match<BusinessEvent.EmployeePermissionsChanged> {
                    it.employeeUserId == employee.userId && it.permissions == BusinessPermissions.VIEW_ONLY &&
                        !it.suspended && it.changedAt != null
                },
                any(),
            )
        }
    }

    @Test
    fun `should return the employee unchanged without writing or publishing when already suspended`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId, suspendedAt = Instant.fromEpochMilliseconds(1))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        assertEquals(employee, result.getOrNull())
        coVerify(exactly = 0) { fixture.employeeDataSource.setSuspendedAt(any(), any()) }
        coVerify(exactly = 0) {
            fixture.eventProducer.send(any(BusinessEvent.EmployeePermissionsChanged::class), any())
        }
    }

    @Test
    fun `should return the employee unchanged without writing or publishing when already active`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = false)

        then()
        assertEquals(employee, result.getOrNull())
        coVerify(exactly = 0) { fixture.employeeDataSource.setSuspendedAt(any(), any()) }
        coVerify(exactly = 0) {
            fixture.eventProducer.send(any(BusinessEvent.EmployeePermissionsChanged::class), any())
        }
    }

    @Test
    fun `should reject suspending the business owner`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val owner = Employee.stub(
            businessId = businessId,
            userId = requestUserId,
            permissions = BusinessPermissions.FULL,
        )
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, owner.id) } returns owner
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, owner.id, suspended = true)

        then()
        assertTrue(result.exceptionOrNull() is SetEmployeeSuspension.Error.OwnerSuspensionNotAllowed)
        coVerify(exactly = 0) { fixture.employeeDataSource.setSuspendedAt(any(), any()) }
        coVerify(exactly = 0) {
            fixture.eventProducer.send(any(BusinessEvent.EmployeePermissionsChanged::class), any())
        }
    }

    @Test
    fun `should return failure when employee does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employeeId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employeeId) } returns null
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employeeId, suspended = true)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should return failure when caller is not the business owner`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.isOwner(requestUserId, businessId) } returns false
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.employeeDataSource.getEmployee(any(), any()) }
        coVerify(exactly = 0) {
            fixture.eventProducer.send(any(BusinessEvent.EmployeePermissionsChanged::class), any())
        }
    }

    @Test
    fun `should refuse to suspend an employee who still has upcoming appointments`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { getEmployeeUpcomingBookings(businessId, employee.id) } returns
                Result.success(EmployeeUpcomingBookings.stub(appointments = 2))
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        assertTrue(result.exceptionOrNull() is SetEmployeeSuspension.Error.EmployeeHasUpcomingBookings)
        coVerify(exactly = 0) { fixture.businessDataSource.lockBusiness(any(), any()) }
        coVerify(exactly = 0) { fixture.employeeDataSource.setSuspendedAt(any(), any()) }
        coVerify(exactly = 0) {
            fixture.eventProducer.send(any(BusinessEvent.EmployeePermissionsChanged::class), any())
        }
    }

    @Test
    fun `should refuse to suspend an employee who still has pending requests`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { getEmployeeUpcomingBookings(businessId, employee.id) } returns
                Result.success(EmployeeUpcomingBookings.stub(requests = 1))
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        assertTrue(result.exceptionOrNull() is SetEmployeeSuspension.Error.EmployeeHasUpcomingBookings)
        coVerify(exactly = 0) { fixture.employeeDataSource.setSuspendedAt(any(), any()) }
    }

    @Test
    fun `should not suspend the employee when appointments can't tell their upcoming bookings`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId)
        val unreachable = IllegalStateException("appointments unreachable")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { getEmployeeUpcomingBookings(businessId, employee.id) } returns Result.failure(unreachable)
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        assertEquals(unreachable, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.employeeDataSource.setSuspendedAt(any(), any()) }
    }

    @Test
    fun `should ask appointments for the bookings outside any transaction`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId)
        val askedInTransaction = mutableListOf<Boolean>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { employeeDataSource.setSuspendedAt(employee.id, any()) } returns
                employee.copy(suspendedAt = Instant.fromEpochMilliseconds(1))
            coEvery { getEmployeeUpcomingBookings(businessId, employee.id) } coAnswers {
                askedInTransaction += transactionManager.isInTransaction()
                Result.success(EmployeeUpcomingBookings.stub())
            }
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        assertTrue(result.isSuccess)
        assertEquals(listOf(false), askedInTransaction)
        coVerifyOrder {
            fixture.businessDataSource.isOwner(requestUserId, businessId)
            fixture.getEmployeeUpcomingBookings(businessId, employee.id)
            fixture.businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE)
            fixture.employeeDataSource.setSuspendedAt(employee.id, any())
        }
    }

    @Test
    fun `should not ask appointments before the caller is known to own the business`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.isOwner(requestUserId, businessId) } returns false
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, Uuid.random(), suspended = true)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.getEmployeeUpcomingBookings(any(), any()) }
    }

    @Test
    fun `should not ask appointments when suspending the business owner`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val owner = Employee.stub(businessId = businessId, userId = requestUserId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, owner.id) } returns owner
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, owner.id, suspended = true)

        then()
        assertTrue(result.exceptionOrNull() is SetEmployeeSuspension.Error.OwnerSuspensionNotAllowed)
        coVerify(exactly = 0) { fixture.getEmployeeUpcomingBookings(any(), any()) }
    }

    @Test
    fun `should not ask appointments when the employee is already suspended`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId, suspendedAt = Instant.fromEpochMilliseconds(1))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = true)

        then()
        assertEquals(employee, result.getOrNull())
        coVerify(exactly = 0) { fixture.getEmployeeUpcomingBookings(any(), any()) }
    }

    @Test
    fun `should reinstate an employee without asking appointments for their bookings`() = runUnitTest {
        given()
        val fixture = SutFixture(requestUserId, businessId)
        val employee = Employee.stub(businessId = businessId, suspendedAt = Instant.fromEpochMilliseconds(1))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
            coEvery { employeeDataSource.setSuspendedAt(employee.id, null) } returns employee.copy(suspendedAt = null)
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, employee.id, suspended = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.getEmployeeUpcomingBookings(any(), any()) }
    }
}
