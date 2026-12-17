package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.LockedBusiness
import com.bookk.business.domain.datasource.RowLock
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class DeleteBusinessLogoImplTest {

    private class SutFixture {
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val businessDataSource = mockk<BusinessDataSource>(relaxUnitFun = true)
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = DeleteBusinessLogoImpl(businessDataSource, businessPermissionDataSource, transactionManager)

        fun businessWithPermission(permission: ResourcePermission) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns LockedBusiness.stub()
            coEvery {
                businessPermissionDataSource.getPermission(userId, businessId, BusinessResource.BUSINESS)
            } returns permission
        }
    }

    @Test
    fun `should delete the logo after locking the business and checking the update permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.businessWithPermission(ResourcePermission(view = true, update = true, delete = false))

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.businessDataSource.lockBusiness(fixture.businessId, RowLock.EXCLUSIVE)
            fixture.businessPermissionDataSource.getPermission(
                fixture.userId,
                fixture.businessId,
                BusinessResource.BUSINESS,
            )
            fixture.businessDataSource.deleteLogo(fixture.businessId)
        }
    }

    @Test
    fun `should return not found when the business does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.businessDataSource.lockBusiness(fixture.businessId, RowLock.EXCLUSIVE) } returns null

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.businessDataSource.deleteLogo(any()) }
    }

    @Test
    fun `should not let a caller without the business update permission remove the logo`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.businessWithPermission(ResourcePermission(view = true, update = false, delete = true))

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.businessDataSource.deleteLogo(any()) }
    }
}
