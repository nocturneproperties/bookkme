package com.bookk.business.domain.impl.operation.service

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.service.entity.ServiceGroup
import com.bookk.business.domain.api.service.operation.UpdateServiceGroup
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateServiceGroupImplTest {

    private class SutFixture {
        val userId = Uuid.random()
        val serviceDataSource = mockk<ServiceDataSource>()
        val businessDataSource = mockk<BusinessDataSource> {
            coEvery { lockBusiness(any(), RowLock.EXCLUSIVE) } returns LockedBusiness.stub()
        }
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = UpdateServiceGroupImpl(
            serviceDataSource,
            businessDataSource,
            businessPermissionDataSource,
            transactionManager,
        )

        fun grantServices(businessId: Uuid, permission: ResourcePermission) {
            coEvery {
                businessPermissionDataSource.getPermission(userId, businessId, BusinessResource.SERVICES)
            } returns permission
        }
    }

    @Test
    fun `should return the stored group when the name is changed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val group = ServiceGroup.stub(name = "Nails")
        val stored = group.copy(createdAt = Instant.parse("2026-01-01T00:00:00Z"))
        with(fixture) {
            transactionManager.mockTransaction()
            grantServices(group.businessId, ResourcePermission(view = false, update = true, delete = false))
            coEvery { serviceDataSource.editServiceGroup(group) } returns stored
        }

        whenn()
        val result = fixture.sut(fixture.userId, group)

        then()
        assertEquals(stored, result.getOrNull())
    }

    @Test
    fun `should accept a name of the maximum length`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val group = ServiceGroup.stub(name = "a".repeat(ServiceGroup.MAX_NAME_LENGTH))
        with(fixture) {
            transactionManager.mockTransaction()
            grantServices(group.businessId, ResourcePermission(view = false, update = true, delete = false))
            coEvery { serviceDataSource.editServiceGroup(group) } returns group
        }

        whenn()
        val result = fixture.sut(fixture.userId, group)

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should lock the business before checking the permission and renaming the group`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val group = ServiceGroup.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            grantServices(group.businessId, ResourcePermission(view = false, update = true, delete = false))
            coEvery { serviceDataSource.editServiceGroup(group) } returns group
        }

        whenn()
        fixture.sut(fixture.userId, group)

        then()
        coVerifyOrder {
            fixture.businessDataSource.lockBusiness(group.businessId, RowLock.EXCLUSIVE)
            fixture.businessPermissionDataSource.getPermission(
                fixture.userId,
                group.businessId,
                BusinessResource.SERVICES,
            )
            fixture.serviceDataSource.editServiceGroup(group)
        }
    }

    @Test
    fun `should return validation error without opening a transaction when the name is blank`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val group = ServiceGroup.stub(name = "  ")

        whenn()
        val result = fixture.sut(fixture.userId, group)

        then()
        assertTrue(result.exceptionOrNull() is UpdateServiceGroup.Error.ValidationError)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return validation error without opening a transaction when the name is too long`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val group = ServiceGroup.stub(name = "a".repeat(ServiceGroup.MAX_NAME_LENGTH + 1))

        whenn()
        val result = fixture.sut(fixture.userId, group)

        then()
        assertTrue(result.exceptionOrNull() is UpdateServiceGroup.Error.ValidationError)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return group exists when another group of the business has the name`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val group = ServiceGroup.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            grantServices(group.businessId, ResourcePermission(view = false, update = true, delete = false))
            coEvery { serviceDataSource.editServiceGroup(group) } throws
                Error.UniqueConstraintFailed("", RuntimeException())
        }

        whenn()
        val result = fixture.sut(fixture.userId, group)

        then()
        assertTrue(result.exceptionOrNull() is UpdateServiceGroup.Error.ServiceGroupExist)
    }

    @Test
    fun `should return not found when the business does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val group = ServiceGroup.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(group.businessId, RowLock.EXCLUSIVE) } returns null
        }

        whenn()
        val result = fixture.sut(fixture.userId, group)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.serviceDataSource.editServiceGroup(any()) }
    }

    @Test
    fun `should return not found when the group does not belong to the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val group = ServiceGroup.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            grantServices(group.businessId, ResourcePermission(view = false, update = true, delete = false))
            coEvery { serviceDataSource.editServiceGroup(group) } throws Error.NotFound()
        }

        whenn()
        val result = fixture.sut(fixture.userId, group)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should return operation not allowed and rename nothing without the services update permission`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val group = ServiceGroup.stub()
            with(fixture) {
                transactionManager.mockTransaction()
                grantServices(group.businessId, ResourcePermission(view = true, update = false, delete = true))
            }

            whenn()
            val result = fixture.sut(fixture.userId, group)

            then()
            assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
            coVerify(exactly = 0) { fixture.serviceDataSource.editServiceGroup(any()) }
        }
}
