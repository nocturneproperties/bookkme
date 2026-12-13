package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AnalyticsAppointment
import com.bookk.appointments.domain.api.entity.AnalyticsCompletedVisit
import com.bookk.appointments.domain.api.entity.AnalyticsExpiredRequest
import com.bookk.appointments.domain.api.entity.AnalyticsRequest
import com.bookk.appointments.domain.api.entity.AnalyticsRequestTotals
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.operation.GetAnalyticsDays
import com.bookk.appointments.domain.datasource.AppointmentAnalyticsDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.TestClock
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import library.permissions.EmployeeAccessSuspended
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetAnalyticsDaysImplTest {

    private class SutFixture(currency: String = "EUR") {
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val permissionDataSource = mockk<AppointmentPermissionDataSource>()
        val analyticsDataSource = mockk<AppointmentAnalyticsDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val clock = TestClock(Instant.parse("2026-05-20T10:00:00+03:00"))
        val sut = GetAnalyticsDaysImpl(
            subscriptionDataSource,
            permissionDataSource,
            analyticsDataSource,
            transactionManager,
            clock,
        )
        val ownerId: Uuid = Uuid.random()
        val business = BusinessSnapshot.stub(
            timeZone = TimeZone.of("Europe/Kyiv"),
            ownerUserId = ownerId,
            currency = currency,
        )
        val from = LocalDate(2026, 5, 1)
        val to = LocalDate(2026, 5, 31)
        val starts = Instant.parse("2026-05-01T00:00:00+03:00")..<Instant.parse("2026-06-01T00:00:00+03:00")

        fun givenBusiness(
            appointments: List<AnalyticsAppointment> = emptyList(),
            visits: List<AnalyticsCompletedVisit> = emptyList(),
            requests: List<AnalyticsRequest> = emptyList(),
            expiredRequests: List<AnalyticsExpiredRequest> = emptyList(),
        ) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.getBusinessSnapshot(business.id) } returns business
            coEvery { analyticsDataSource.getAppointments(business.id, any(), any()) } returns appointments
            coEvery { analyticsDataSource.getCompletedVisits(business.id, any(), any()) } returns visits
            coEvery { analyticsDataSource.getRequests(business.id, any(), any()) } returns requests
            coEvery { analyticsDataSource.getExpiredRequests(business.id, any(), any()) } returns expiredRequests
        }
    }

    @Test
    fun `should give the owner the totals of every employee in the business currency`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeId = Uuid.random()
        fixture.givenBusiness(
            appointments = listOf(
                AnalyticsAppointment.stub(
                    employeeId = employeeId,
                    start = Instant.parse("2026-05-04T10:00:00+03:00"),
                    status = AppointmentStatus.COMPLETED,
                    basePrice = 1500,
                ),
            ),
        )

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.from, fixture.to)

        then()
        val days = result.getOrThrow()
        assertEquals("EUR", days.currency)
        assertEquals(2, days.scale)
        assertEquals(
            listOf(Triple(LocalDate(2026, 5, 4), employeeId, 1500L)),
            days.days.map {
                Triple(it.day, it.employeeId, it.earned)
            },
        )
        coVerify(exactly = 1) { fixture.analyticsDataSource.getAppointments(fixture.business.id, null, fixture.starts) }
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getCompletedVisits(fixture.business.id, null, fixture.starts)
        }
        coVerify(exactly = 0) { fixture.permissionDataSource.isMember(any(), any()) }
    }

    @Test
    fun `should give an employee only their own totals`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeUserId = Uuid.random()
        fixture.givenBusiness()
        coEvery { fixture.permissionDataSource.isMember(employeeUserId, fixture.business.id) } returns true

        whenn()
        val result = fixture.sut(employeeUserId, fixture.business.id, fixture.from, fixture.to)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getAppointments(fixture.business.id, employeeUserId, fixture.starts)
        }
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getCompletedVisits(fixture.business.id, employeeUserId, fixture.starts)
        }
        coVerify(exactly = 1) { fixture.analyticsDataSource.getRequests(fixture.business.id, employeeUserId, any()) }
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getExpiredRequests(fixture.business.id, employeeUserId, any())
        }
    }

    @Test
    fun `should deny a caller who is neither the owner nor an employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stranger = Uuid.random()
        fixture.givenBusiness()
        coEvery { fixture.permissionDataSource.isMember(stranger, fixture.business.id) } returns false

        whenn()
        val result = fixture.sut(stranger, fixture.business.id, fixture.from, fixture.to)

        then()
        assertTrue(result.exceptionOrNull() is GetAnalyticsDays.Error.AccessDenied)
        coVerify(exactly = 0) { fixture.analyticsDataSource.getAppointments(any(), any(), any()) }
    }

    @Test
    fun `should refuse a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeUserId = Uuid.random()
        fixture.givenBusiness()
        coEvery { fixture.permissionDataSource.isMember(employeeUserId, fixture.business.id) } throws
            EmployeeAccessSuspended()

        whenn()
        val result = fixture.sut(employeeUserId, fixture.business.id, fixture.from, fixture.to)

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
        coVerify(exactly = 0) { fixture.analyticsDataSource.getAppointments(any(), any(), any()) }
    }

    @Test
    fun `should answer not found for an unknown business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(fixture.business.id) } returns null

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.from, fixture.to)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should answer not found for a business that doesn't take appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(fixture.business.id) } returns
            fixture.business.copy(isEnabled = false)

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.from, fixture.to)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should read requests only from sixty days before today`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.givenBusiness()
        val from = LocalDate(2026, 2, 20)
        val to = LocalDate(2026, 5, 20)

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, from, to)

        then()
        assertTrue(result.isSuccess)
        val requestWindow = Instant.parse("2026-03-21T00:00:00+02:00")..<Instant.parse("2026-05-21T00:00:00+03:00")
        coVerify(exactly = 1) { fixture.analyticsDataSource.getRequests(fixture.business.id, null, requestWindow) }
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getExpiredRequests(fixture.business.id, null, requestWindow)
        }
    }

    @Test
    fun `should not read requests for a range that ended over sixty days ago`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.givenBusiness(
            appointments = listOf(AnalyticsAppointment.stub(start = Instant.parse("2026-02-10T10:00:00Z"))),
        )

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, LocalDate(2026, 2, 1), LocalDate(2026, 3, 20))

        then()
        assertNull(result.getOrThrow().days.single().requests)
        coVerify(exactly = 0) { fixture.analyticsDataSource.getRequests(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.analyticsDataSource.getExpiredRequests(any(), any(), any()) }
    }

    @Test
    fun `should count the requests created and expired on each day`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeId = Uuid.random()
        fixture.givenBusiness(
            requests = listOf(
                AnalyticsRequest.stub(employeeId = employeeId, createdAt = Instant.parse("2026-05-04T23:30:00+03:00")),
            ),
            expiredRequests = listOf(
                AnalyticsExpiredRequest.stub(
                    employeeId = employeeId,
                    expiredAt = Instant.parse("2026-05-05T09:00:00+03:00"),
                ),
            ),
        )

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.from, fixture.to)

        then()
        assertEquals(
            listOf(
                LocalDate(2026, 5, 4) to AnalyticsRequestTotals(created = 1, expired = 0),
                LocalDate(2026, 5, 5) to AnalyticsRequestTotals(created = 0, expired = 1),
            ),
            result.getOrThrow().days.map { it.day to it.requests },
        )
    }

    @Test
    fun `should give the scale of a currency without minor units`() = runUnitTest {
        given()
        val fixture = SutFixture(currency = "JPY")
        fixture.givenBusiness()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.from, fixture.to)

        then()
        assertEquals("JPY", result.getOrThrow().currency)
        assertEquals(0, result.getOrThrow().scale)
    }

    @Test
    fun `should accept a range of ninety-two days`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.givenBusiness()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, LocalDate(2026, 3, 1), LocalDate(2026, 5, 31))

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should reject a range of more than ninety-two days before the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, LocalDate(2026, 3, 1), LocalDate(2026, 6, 1))

        then()
        assertTrue(result.exceptionOrNull() is GetAnalyticsDays.Error.RangeInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should reject a range that ends before it starts before the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.to, fixture.from)

        then()
        assertTrue(result.exceptionOrNull() is GetAnalyticsDays.Error.RangeInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should reject dates outside the calendar years the server handles before the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, LocalDate(1969, 12, 31), LocalDate(1970, 1, 1))

        then()
        assertTrue(result.exceptionOrNull() is GetAnalyticsDays.Error.RangeInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }
}
