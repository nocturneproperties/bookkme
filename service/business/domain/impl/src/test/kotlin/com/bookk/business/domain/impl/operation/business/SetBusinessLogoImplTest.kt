package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.BusinessLogo
import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.business.entity.LogoFormat
import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.business.domain.api.business.operation.SetBusinessLogo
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
import io.mockk.slot
import library.permissions.ResourcePermission
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class SetBusinessLogoImplTest {

    private class SutFixture {
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val businessDataSource = mockk<BusinessDataSource>(relaxUnitFun = true)
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val storedLogo = slot<LogoImage>()
        val sut = SetBusinessLogoImpl(businessDataSource, businessPermissionDataSource, transactionManager)

        fun businessWithPermission(permission: ResourcePermission) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns LockedBusiness.stub()
            coEvery {
                businessPermissionDataSource.getPermission(userId, businessId, BusinessResource.BUSINESS)
            } returns permission
            coEvery { businessDataSource.setLogo(businessId, capture(storedLogo)) } returns Unit
        }

        fun assertNoTransaction() {
            coVerify(exactly = 0) { transactionManager.transaction<Any>(any()) }
        }
    }

    @Test
    fun `should store the re-encoded logo and return where to load it from`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.businessWithPermission(UPDATE)

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, TestImages.pngWithText(64, 64, "Secret"))

        then()
        val stored = fixture.storedLogo.captured
        assertEquals(LogoFormat.PNG, stored.format)
        assertFalse(stored.bytes.decodeToString().contains("Secret"))
        assertEquals(BusinessLogo.of(fixture.businessId, stored.version()), result.getOrNull())
    }

    @Test
    fun `should accept a JPEG of exactly 256 by 256 pixels`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.businessWithPermission(UPDATE)

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, TestImages.jpeg(256, 256))

        then()
        assertTrue(result.isSuccess)
        assertEquals(LogoFormat.JPEG, fixture.storedLogo.captured.format)
        assertEquals(256, TestImages.decode(fixture.storedLogo.captured.bytes).width)
    }

    @Test
    fun `should lock the business before checking the permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.businessWithPermission(UPDATE)

        whenn()
        fixture.sut(fixture.userId, fixture.businessId, TestImages.png(32, 32))

        then()
        coVerifyOrder {
            fixture.businessDataSource.lockBusiness(fixture.businessId, RowLock.EXCLUSIVE)
            fixture.businessPermissionDataSource.getPermission(
                fixture.userId,
                fixture.businessId,
                BusinessResource.BUSINESS,
            )
            fixture.businessDataSource.setLogo(fixture.businessId, any())
        }
    }

    @Test
    fun `should reject a file over 200 KB without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, ByteArray(LogoImage.MAX_BYTES + 1))

        then()
        assertTrue(result.exceptionOrNull() is SetBusinessLogo.Error.FileTooLarge)
        fixture.assertNoTransaction()
    }

    @Test
    fun `should reject an image that is neither PNG nor JPEG without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, TestImages.gif(64, 64))

        then()
        assertTrue(result.exceptionOrNull() is SetBusinessLogo.Error.FormatUnsupported)
        fixture.assertNoTransaction()
    }

    @Test
    fun `should reject a PNG whose pixel data can't be read without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val truncated = TestImages.png(64, 64).copyOfRange(0, 40)

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, truncated)

        then()
        assertTrue(result.exceptionOrNull() is SetBusinessLogo.Error.FormatUnsupported)
        fixture.assertNoTransaction()
    }

    @Test
    fun `should reject an image that is not square without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, TestImages.png(128, 96))

        then()
        assertTrue(result.exceptionOrNull() is SetBusinessLogo.Error.NotSquare)
        fixture.assertNoTransaction()
    }

    @Test
    fun `should reject an image larger than 256 by 256 pixels without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, TestImages.png(257, 257))

        then()
        assertTrue(result.exceptionOrNull() is SetBusinessLogo.Error.DimensionsTooLarge)
        fixture.assertNoTransaction()
    }

    @Test
    fun `should return not found when the business does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.businessDataSource.lockBusiness(fixture.businessId, RowLock.EXCLUSIVE) } returns null

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, TestImages.png(32, 32))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.businessDataSource.setLogo(any(), any()) }
    }

    @Test
    fun `should not let a caller without the business update permission set the logo`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.businessWithPermission(ResourcePermission(view = true, update = false, delete = false))

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, TestImages.png(32, 32))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.businessDataSource.setLogo(any(), any()) }
    }

    private companion object {
        val UPDATE = ResourcePermission(view = true, update = true, delete = false)
    }
}
