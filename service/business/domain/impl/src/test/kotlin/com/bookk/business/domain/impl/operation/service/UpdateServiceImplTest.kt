package com.bookk.business.domain.impl.operation.service

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.service.entity.Service
import com.bookk.business.domain.api.service.entity.ServiceGroup
import com.bookk.business.domain.api.service.operation.UpdateService
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.LockedBusiness
import com.bookk.business.domain.datasource.RowLock
import com.bookk.business.domain.datasource.ServiceDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import library.permissions.ResourcePermission
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class UpdateServiceImplTest {

    private class SutFixture {
        val serviceDataSource = mockk<ServiceDataSource>()
        val businessDataSource = mockk<BusinessDataSource>()
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val employeeDataSource = mockk<EmployeeDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = UpdateServiceImpl(
            serviceDataSource,
            businessDataSource,
            businessPermissionDataSource,
            employeeDataSource,
            transactionManager,
        )

        fun allowServiceUpdates(userId: Uuid, businessId: Uuid) {
            coEvery {
                businessPermissionDataSource.getPermission(userId, businessId, BusinessResource.SERVICES)
            } returns
                ResourcePermission(view = false, update = true, delete = false)
        }

        fun givenServiceEdited(userId: Uuid, service: Service, providers: Set<Uuid>) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.getServiceGroup(service.group.id, service.businessId) } returns service.group
            coEvery { serviceDataSource.editService(service) } returns service
            coEvery { employeeDataSource.getServiceEmployeeIds(service.businessId, service.id) } returns providers
            coEvery { employeeDataSource.assignService(any(), any(), any()) } returns Unit
            coEvery { employeeDataSource.unassignService(any(), any(), any()) } returns Unit
        }

        fun givenEmployeesPermission(userId: Uuid, businessId: Uuid, permission: ResourcePermission) {
            coEvery {
                businessPermissionDataSource.getPermission(userId, businessId, BusinessResource.EMPLOYEES)
            } returns permission
        }

        fun givenCaller(userId: Uuid, businessId: Uuid, employee: Employee?) {
            coEvery { employeeDataSource.getEmployeeByUserId(businessId, userId) } returns employee
        }

        fun givenExisting(businessId: Uuid, ids: Set<Uuid>) {
            coEvery { employeeDataSource.getExistingEmployeeIds(businessId, any()) } answers {
                secondArg<Set<Uuid>>() intersect ids
            }
        }
    }

    @Test
    fun `should return success when update service with valid data`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        with(fixture) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.getServiceGroup(service.group.id, service.businessId) } returns service.group
            coEvery { serviceDataSource.editService(service) } returns service
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.isSuccess)
        assertEquals(service, result.getOrNull())
    }

    @Test
    fun `should price the service in the business currency whatever currency the request carries`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        val priced = service.copy(price = Money.parse("EUR 100"))
        with(fixture) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("EUR")
            coEvery { serviceDataSource.getServiceGroup(service.group.id, service.businessId) } returns service.group
            coEvery { serviceDataSource.editService(priced) } returns priced
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertEquals(priced, result.getOrNull())
        coVerify(exactly = 1) { fixture.serviceDataSource.editService(priced) }
    }

    @Test
    fun `should return failure when the price has more decimals than the business currency allows`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100.50"))
        with(fixture) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("JPY")
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.exceptionOrNull() is UpdateService.Error.PricePrecisionInvalid)
        coVerify(exactly = 0) { fixture.serviceDataSource.editService(any()) }
    }

    @Test
    fun `should return not found when the business does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns null
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.businessPermissionDataSource.getPermission(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.serviceDataSource.editService(any()) }
    }

    @Test
    fun `should return failure when name is blank`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(name = "")

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is UpdateService.Error.ValidationError)
    }

    @Test
    fun `should return failure when permission denied`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("USD")
            coEvery {
                businessPermissionDataSource.getPermission(userId, service.businessId, BusinessResource.SERVICES)
            } returns ResourcePermission(view = true, update = false, delete = false)
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.serviceDataSource.getServiceGroup(any(), any()) }
        coVerify(exactly = 0) { fixture.serviceDataSource.editService(any()) }
    }

    @Test
    fun `should return failure when service already exists`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.getServiceGroup(service.group.id, service.businessId) } returns service.group
            coEvery { serviceDataSource.editService(service) } throws
                Error.UniqueConstraintFailed("", RuntimeException())
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is UpdateService.Error.ServiceExist)
    }

    @Test
    fun `should return failure when the stored business currency is not supported`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("usd")
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.exceptionOrNull() is UpdateService.Error.BusinessCurrencyInvalid)
        coVerify(exactly = 0) { fixture.serviceDataSource.editService(any()) }
    }

    @Test
    fun `should return failure when the service group does not belong to the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.getServiceGroup(service.group.id, service.businessId) } returns null
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.exceptionOrNull() is UpdateService.Error.ServiceGroupNotFound)
        coVerify(exactly = 0) { fixture.serviceDataSource.editService(any()) }
    }

    @Test
    fun `should store and return the stored service group instead of the one in the request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val storedGroup = ServiceGroup.stub(name = "Stored")
        val service = Service.stub(
            businessId = storedGroup.businessId,
            group = storedGroup.copy(name = "Sent by client"),
        )
        val resolved = service.copy(group = storedGroup)
        with(fixture) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.getServiceGroup(storedGroup.id, service.businessId) } returns storedGroup
            coEvery { serviceDataSource.editService(resolved) } returns resolved
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertEquals(storedGroup, result.getOrNull()?.group)
        coVerify(exactly = 1) { fixture.serviceDataSource.editService(resolved) }
    }

    @Test
    fun `should lock the business before any other read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            allowServiceUpdates(userId, service.businessId)
            coEvery { businessDataSource.lockBusiness(service.businessId, RowLock.SHARED) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.getServiceGroup(service.group.id, service.businessId) } returns service.group
            coEvery { serviceDataSource.editService(service) } returns service
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.businessDataSource.lockBusiness(service.businessId, RowLock.SHARED)
            fixture.businessPermissionDataSource.getPermission(userId, service.businessId, BusinessResource.SERVICES)
            fixture.serviceDataSource.getServiceGroup(service.group.id, service.businessId)
            fixture.serviceDataSource.editService(service)
        }
    }

    @Test
    fun `should give the service to exactly the requested employees`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        val leaving = Uuid.random()
        val staying = Uuid.random()
        val joining = Uuid.random()
        with(fixture) {
            givenServiceEdited(userId, service, providers = setOf(leaving, staying))
            givenCaller(userId, service.businessId, Employee.stub(businessId = service.businessId))
            givenEmployeesPermission(userId, service.businessId, ResourcePermission(false, update = true, false))
            givenExisting(service.businessId, setOf(leaving, staying, joining))
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = listOf(staying, joining))

        then()
        assertEquals(service, result.getOrNull())
        coVerify(exactly = 1) {
            fixture.employeeDataSource.assignService(service.businessId, service.id, setOf(joining))
            fixture.employeeDataSource.unassignService(service.businessId, service.id, setOf(leaving))
        }
    }

    @Test
    fun `should change nothing when the requested employees already provide the service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        val provider = Uuid.random()
        fixture.givenServiceEdited(userId, service, providers = setOf(provider))

        whenn()
        val result = fixture.sut(userId, service, employeeIds = listOf(provider))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) {
            fixture.employeeDataSource.assignService(any(), any(), any())
            fixture.employeeDataSource.unassignService(any(), any(), any())
            fixture.businessPermissionDataSource.getPermission(userId, service.businessId, BusinessResource.EMPLOYEES)
        }
    }

    @Test
    fun `should keep the employees of the service when the request has no employee list`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        fixture.givenServiceEdited(userId, service, providers = setOf(Uuid.random()))

        whenn()
        val result = fixture.sut(userId, service, employeeIds = null)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.employeeDataSource.getServiceEmployeeIds(any(), any()) }
        coVerify(exactly = 0) { fixture.employeeDataSource.unassignService(any(), any(), any()) }
    }

    @Test
    fun `should take the service from every employee when the request lists none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        val providers = setOf(Uuid.random(), Uuid.random())
        with(fixture) {
            givenServiceEdited(userId, service, providers = providers)
            givenCaller(userId, service.businessId, null)
            givenEmployeesPermission(userId, service.businessId, ResourcePermission(false, update = true, false))
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = emptyList())

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.employeeDataSource.unassignService(service.businessId, service.id, providers)
        }
        coVerify(exactly = 0) { fixture.employeeDataSource.assignService(any(), any(), any()) }
    }

    @Test
    fun `should refuse more employees than a service can be given at once before the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeIds = List(Service.MAX_EMPLOYEES + 1) { Uuid.random() }

        whenn()
        val result = fixture.sut(Uuid.random(), Service.stub(), employeeIds)

        then()
        assertTrue(result.exceptionOrNull() is UpdateService.Error.EmployeesTooMany)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse an employee who is not in the business and change nothing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        val provider = Uuid.random()
        with(fixture) {
            givenServiceEdited(userId, service, providers = setOf(provider))
            givenCaller(userId, service.businessId, null)
            givenEmployeesPermission(userId, service.businessId, ResourcePermission(false, update = true, false))
            givenExisting(service.businessId, emptySet())
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = listOf(Uuid.random()))

        then()
        assertTrue(result.exceptionOrNull() is UpdateService.Error.EmployeeNotFound)
        coVerify(exactly = 0) { fixture.employeeDataSource.assignService(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.employeeDataSource.unassignService(any(), any(), any()) }
    }

    @Test
    fun `should refuse changing who provides the service without the employees update permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        val provider = Uuid.random()
        with(fixture) {
            givenServiceEdited(userId, service, providers = setOf(provider))
            givenCaller(userId, service.businessId, Employee.stub(businessId = service.businessId, userId = userId))
            givenEmployeesPermission(userId, service.businessId, ResourcePermission(true, update = false, true))
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = emptyList())

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.employeeDataSource.unassignService(any(), any(), any()) }
    }

    @Test
    fun `should let a caller who can view employees stop providing the service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        val caller = Employee.stub(businessId = service.businessId, userId = userId)
        val other = Uuid.random()
        with(fixture) {
            givenServiceEdited(userId, service, providers = setOf(caller.id, other))
            givenCaller(userId, service.businessId, caller)
            givenEmployeesPermission(userId, service.businessId, ResourcePermission(true, update = false, false))
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = listOf(other))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.employeeDataSource.unassignService(service.businessId, service.id, setOf(caller.id))
        }
    }

    @Test
    fun `should refuse a caller without access to employees to stop providing the service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val service = Service.stub(price = Money.parse("USD 100"))
        val caller = Employee.stub(businessId = service.businessId, userId = userId)
        with(fixture) {
            givenServiceEdited(userId, service, providers = setOf(caller.id))
            givenCaller(userId, service.businessId, caller)
            givenEmployeesPermission(userId, service.businessId, ResourcePermission.NONE)
        }

        whenn()
        val result = fixture.sut(userId, service, employeeIds = emptyList())

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.employeeDataSource.unassignService(any(), any(), any()) }
    }
}
