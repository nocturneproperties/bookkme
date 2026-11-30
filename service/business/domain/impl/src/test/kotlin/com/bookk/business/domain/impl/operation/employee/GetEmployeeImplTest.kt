package com.bookk.business.domain.impl.operation.employee

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.operation.GetEmployee
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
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
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetEmployeeImplTest {

    private class SutFixture {
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val employeeDataSource = mockk<EmployeeDataSource>()
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = GetEmployeeImpl(employeeDataSource, businessPermissionDataSource, transactionManager)

        fun grantPermission(permission: ResourcePermission) {
            coEvery {
                businessPermissionDataSource.getPermission(userId, businessId, BusinessResource.EMPLOYEES)
            } returns
                permission
        }
    }

    @Test
    fun `should return the employee of the business to a caller who can view employees`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(businessId = fixture.businessId, label = "Senior stylist")
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission(view = true, update = false, delete = false))
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
        }

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, employee.id)

        then()
        assertEquals(employee, result.getOrThrow())
    }

    @Test
    fun `should return a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(
            businessId = fixture.businessId,
            suspendedAt = Instant.fromEpochSeconds(1_800_000_000),
        )
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission.FULL)
            coEvery { employeeDataSource.getEmployee(businessId, employee.id) } returns employee
        }

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, employee.id)

        then()
        assertEquals(employee.suspendedAt, result.getOrThrow().suspendedAt)
    }

    @Test
    fun `should return not found when the business has no such employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val id = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission.FULL)
            coEvery { employeeDataSource.getEmployee(businessId, id) } returns null
        }

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, id)

        then()
        assertTrue(result.exceptionOrNull() is GetEmployee.Error.NotFound)
        coVerify(exactly = 1) { fixture.employeeDataSource.getEmployee(fixture.businessId, id) }
    }

    @Test
    fun `should return failure when the caller cannot view employees`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission(view = false, update = true, delete = true))
        }

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, Uuid.random())

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.employeeDataSource.getEmployee(any(), any()) }
    }

    @Test
    fun `should return failure when the caller is a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessPermissionDataSource.getPermission(any(), any(), BusinessResource.EMPLOYEES) } throws
                EmployeeAccessSuspended()
        }

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, Uuid.random())

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
        coVerify(exactly = 0) { fixture.employeeDataSource.getEmployee(any(), any()) }
    }
}
