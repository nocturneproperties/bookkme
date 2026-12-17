package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.business.domain.api.business.operation.GetBusinessLogo
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class GetBusinessLogoImplTest {

    private class SutFixture {
        val businessId = Uuid.random()
        val businessDataSource = mockk<BusinessDataSource>()
        val transactionManager = mockk<TransactionManager>().apply { mockTransaction() }
        val sut = GetBusinessLogoImpl(businessDataSource, transactionManager)
    }

    @Test
    fun `should return the stored logo`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val logo = LogoImage.stub()
        coEvery { fixture.businessDataSource.getLogo(fixture.businessId) } returns logo

        whenn()
        val result = fixture.sut(fixture.businessId)

        then()
        assertSame(logo, result.getOrNull())
    }

    @Test
    fun `should return not found when the business has no logo`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.businessDataSource.getLogo(fixture.businessId) } returns null

        whenn()
        val result = fixture.sut(fixture.businessId)

        then()
        assertTrue(result.exceptionOrNull() is GetBusinessLogo.Error.NotFound)
    }
}
