package com.bookk.business.domain.impl.operation.client

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.client.entity.ClientAnalytics
import com.bookk.business.domain.api.client.operation.GetClientAnalytics
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.ClientDataSource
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
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetClientAnalyticsImplTest {

    private class SutFixture {
        val ownerId = Uuid.random()
        val businessId = Uuid.random()
        val businessDataSource = mockk<BusinessDataSource>()
        val clientDataSource = mockk<ClientDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = GetClientAnalyticsImpl(businessDataSource, clientDataSource, transactionManager)

        fun givenBusiness(timeZone: TimeZone = TimeZone.UTC) {
            coEvery { businessDataSource.getBusinessById(businessId) } returns
                Business.stub(id = businessId, ownerId = ownerId, timeZone = timeZone)
        }
    }

    @Test
    fun `should return the client counts of the period to the owner`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val counts = ClientAnalytics.stub(newOnline = 3, newByTeam = 2, withAccount = 10, withoutAccount = 7)
        with(fixture) {
            transactionManager.mockTransaction()
            givenBusiness()
            coEvery { clientDataSource.getClientAnalytics(businessId, any()) } returns counts
        }

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.businessId, NOVEMBER_FIRST, NOVEMBER_LAST)

        then()
        assertEquals(counts, result.getOrThrow())
    }

    @Test
    fun `should count clients created from the start of the first day to the end of the last one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            givenBusiness()
            coEvery { clientDataSource.getClientAnalytics(any(), any()) } returns ClientAnalytics.stub()
        }

        whenn()
        fixture.sut(fixture.ownerId, fixture.businessId, NOVEMBER_FIRST, NOVEMBER_LAST)

        then()
        val period = Instant.parse("2026-11-01T00:00:00Z")..<Instant.parse("2026-12-01T00:00:00Z")
        coVerify(exactly = 1) { fixture.clientDataSource.getClientAnalytics(fixture.businessId, period) }
    }

    @Test
    fun `should bound the period by the local days of the business time zone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            givenBusiness(timeZone = TimeZone.of("Europe/Kyiv"))
            coEvery { clientDataSource.getClientAnalytics(any(), any()) } returns ClientAnalytics.stub()
        }

        whenn()
        fixture.sut(fixture.ownerId, fixture.businessId, LocalDate(2026, 10, 1), LocalDate(2026, 10, 31))

        then()
        val summerTimeStart = Instant.parse("2026-09-30T21:00:00Z")
        val winterTimeEnd = Instant.parse("2026-10-31T22:00:00Z")
        coVerify(exactly = 1) {
            fixture.clientDataSource.getClientAnalytics(fixture.businessId, summerTimeStart..<winterTimeEnd)
        }
    }

    @Test
    fun `should cover the whole local day when the period is one day`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            givenBusiness(timeZone = TimeZone.of("America/New_York"))
            coEvery { clientDataSource.getClientAnalytics(any(), any()) } returns ClientAnalytics.stub()
        }

        whenn()
        fixture.sut(fixture.ownerId, fixture.businessId, NOVEMBER_FIRST, NOVEMBER_FIRST)

        then()
        val period = Instant.parse("2026-11-01T04:00:00Z")..<Instant.parse("2026-11-02T05:00:00Z")
        coVerify(exactly = 1) { fixture.clientDataSource.getClientAnalytics(fixture.businessId, period) }
    }

    @Test
    fun `should refuse a period that ends before it starts without a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.businessId, NOVEMBER_LAST, NOVEMBER_FIRST)

        then()
        assertTrue(result.exceptionOrNull() is GetClientAnalytics.Error.RangeInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a period that starts before 1970 without a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.businessId, LocalDate(1969, 12, 31), NOVEMBER_LAST)

        then()
        assertTrue(result.exceptionOrNull() is GetClientAnalytics.Error.RangeInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a period that ends after 9999 without a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.businessId, NOVEMBER_FIRST, LocalDate(10000, 1, 1))

        then()
        assertTrue(result.exceptionOrNull() is GetClientAnalytics.Error.RangeInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should deny the analytics to anyone but the owner`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            givenBusiness()
        }

        whenn()
        val result = fixture.sut(Uuid.random(), fixture.businessId, NOVEMBER_FIRST, NOVEMBER_LAST)

        then()
        assertTrue(result.exceptionOrNull() is GetClientAnalytics.Error.AccessDenied)
        coVerify(exactly = 0) { fixture.clientDataSource.getClientAnalytics(any(), any()) }
    }

    @Test
    fun `should report a business that does not exist as not found`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.getBusinessById(businessId) } returns null
        }

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.businessId, NOVEMBER_FIRST, NOVEMBER_LAST)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.clientDataSource.getClientAnalytics(any(), any()) }
    }

    private companion object {
        val NOVEMBER_FIRST = LocalDate(2026, 11, 1)
        val NOVEMBER_LAST = LocalDate(2026, 11, 30)
    }
}
