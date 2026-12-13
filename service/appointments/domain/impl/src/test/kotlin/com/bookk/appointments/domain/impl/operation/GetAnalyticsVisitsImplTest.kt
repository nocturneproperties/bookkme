package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AnalyticsClientVisit
import com.bookk.appointments.domain.api.entity.AnalyticsClientVisits
import com.bookk.appointments.domain.api.entity.AnalyticsSyncToken
import com.bookk.appointments.domain.api.entity.AnalyticsVisit
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.operation.GetAnalyticsVisits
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetAnalyticsVisitsImplTest {

    private class SutFixture(currency: String = "EUR") {
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val permissionDataSource = mockk<AppointmentPermissionDataSource>()
        val analyticsDataSource = mockk<AppointmentAnalyticsDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val now: Instant = Instant.parse("2026-05-20T10:00:00+03:00")
        val sut = GetAnalyticsVisitsImpl(
            subscriptionDataSource,
            permissionDataSource,
            analyticsDataSource,
            transactionManager,
            TestClock(now),
        )
        val ownerId: Uuid = Uuid.random()
        val business = BusinessSnapshot.stub(
            timeZone = TimeZone.of("Europe/Kyiv"),
            ownerUserId = ownerId,
            currency = currency,
        )

        fun givenBusiness(
            visits: List<AnalyticsClientVisit> = emptyList(),
            scheduled: Set<Uuid> = emptySet(),
            rewrittenAt: Instant? = null,
            earliestEditableStart: Instant? = null,
        ) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.getBusinessSnapshot(business.id) } returns business
            coEvery { subscriptionDataSource.getVisitsRewrittenAt(business.id) } returns rewrittenAt
            coEvery { analyticsDataSource.getClientVisits(business.id, any(), any()) } returns visits
            coEvery { analyticsDataSource.getScheduledClientIds(business.id, any(), any()) } returns scheduled
            coEvery {
                analyticsDataSource.getEarliestStartEndingFrom(business.id, any(), any(), any())
            } returns earliestEditableStart
        }

        fun tokenIssuedAt(
            issuedAt: Instant,
            businessId: Uuid = business.id,
            employeeUserId: Uuid? = null,
        ): String {
            return AnalyticsSyncToken(issuedAt, businessId, employeeUserId).encode()
        }
    }

    @Test
    fun `should give the owner the full history of every client when no token is given`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val returning = Uuid.random()
        val newcomer = Uuid.random()
        val firstEmployee = Uuid.random()
        val secondEmployee = Uuid.random()
        val scheduled = setOf(newcomer)
        fixture.givenBusiness(
            visits = listOf(
                AnalyticsClientVisit.stub(
                    clientId = returning,
                    employeeId = secondEmployee,
                    start = Instant.parse("2026-05-04T10:00:00+03:00"),
                    finalPrice = 1500,
                    hasAccount = true,
                ),
                AnalyticsClientVisit.stub(
                    clientId = newcomer,
                    employeeId = firstEmployee,
                    start = Instant.parse("2026-05-02T12:00:00+03:00"),
                    status = AppointmentStatus.NO_SHOW,
                ),
                AnalyticsClientVisit.stub(
                    clientId = returning,
                    employeeId = firstEmployee,
                    start = Instant.parse("2026-05-01T00:30:00+03:00"),
                    finalPrice = 900,
                ),
            ),
            scheduled = scheduled,
        )

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, null)

        then()
        val visits = result.getOrThrow()
        val firstDay = LocalDate(2026, 5, 1).toEpochDays().toInt()
        assertEquals("EUR", visits.currency)
        assertEquals(2, visits.scale)
        assertTrue(visits.full)
        assertNull(visits.visitsFrom)
        assertEquals(listOf(secondEmployee, firstEmployee), visits.employeeIds)
        assertEquals(
            setOf(
                AnalyticsClientVisits(
                    clientId = returning,
                    visits = listOf(
                        AnalyticsVisit(firstDay, 1, AppointmentStatus.COMPLETED, 900, false),
                        AnalyticsVisit(3, 0, AppointmentStatus.COMPLETED, 1500, true),
                    ),
                ),
                AnalyticsClientVisits(
                    clientId = newcomer,
                    visits = listOf(AnalyticsVisit(firstDay + 1, 1, AppointmentStatus.NO_SHOW, 1000, false)),
                ),
            ),
            visits.clients.toSet(),
        )
        assertEquals(scheduled.toList(), visits.scheduledClientIds)
        assertEquals(
            AnalyticsSyncToken(fixture.now, fixture.business.id, null),
            AnalyticsSyncToken.decodeOrNull(visits.syncToken),
        )
        coVerify(exactly = 1) { fixture.analyticsDataSource.getClientVisits(fixture.business.id, null, null) }
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getScheduledClientIds(fixture.business.id, null, fixture.now)
        }
        coVerify(exactly = 0) { fixture.permissionDataSource.isMember(any(), any()) }
    }

    @Test
    fun `should give visits on the same day a delta of zero`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val clientId = Uuid.random()
        val employeeId = Uuid.random()
        fixture.givenBusiness(
            visits = listOf(
                AnalyticsClientVisit.stub(clientId, employeeId, Instant.parse("2026-05-04T09:00:00+03:00")),
                AnalyticsClientVisit.stub(clientId, employeeId, Instant.parse("2026-05-04T18:00:00+03:00")),
            ),
        )

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, null)

        then()
        assertEquals(listOf(0, 0), result.getOrThrow().clients.single().visits.map { it.employee })
        assertEquals(0, result.getOrThrow().clients.single().visits.last().dayDelta)
    }

    @Test
    fun `should send only the visits from eight days before the local date of a recent token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.givenBusiness()
        val issuedAt = Instant.parse("2026-05-19T00:30:00+03:00")

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.tokenIssuedAt(issuedAt))

        then()
        val visits = result.getOrThrow()
        assertFalse(visits.full)
        assertEquals(LocalDate(2026, 5, 11), visits.visitsFrom)
        val startingFrom = Instant.parse("2026-05-11T00:00:00+03:00")
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getClientVisits(fixture.business.id, null, startingFrom)
        }
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getEarliestStartEndingFrom(
                fixture.business.id,
                null,
                issuedAt - 7.days - 5.minutes,
                startingFrom,
            )
        }
    }

    @Test
    fun `should start the recent visits at the earliest long appointment that can still change`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.givenBusiness(earliestEditableStart = Instant.parse("2026-05-08T22:00:00+03:00"))
        val issuedAt = Instant.parse("2026-05-19T00:30:00+03:00")

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.tokenIssuedAt(issuedAt))

        then()
        val visits = result.getOrThrow()
        assertFalse(visits.full)
        assertEquals(LocalDate(2026, 5, 8), visits.visitsFrom)
        val startingFrom = Instant.parse("2026-05-08T00:00:00+03:00")
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getClientVisits(fixture.business.id, null, startingFrom)
        }
    }

    @Test
    fun `should send the full history when visits were rewritten after the token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val issuedAt = fixture.now - 2.days
        fixture.givenBusiness(rewrittenAt = issuedAt + 1.hours)

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.tokenIssuedAt(issuedAt))

        then()
        assertTrue(result.getOrThrow().full)
        coVerify(exactly = 1) { fixture.analyticsDataSource.getClientVisits(fixture.business.id, null, null) }
    }

    @Test
    fun `should send the full history when visits were rewritten just before the token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val issuedAt = fixture.now - 2.days
        fixture.givenBusiness(rewrittenAt = issuedAt - 4.minutes)

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.tokenIssuedAt(issuedAt))

        then()
        assertTrue(result.getOrThrow().full)
    }

    @Test
    fun `should send only the recent visits when visits were rewritten well before the token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val issuedAt = fixture.now - 2.days
        fixture.givenBusiness(rewrittenAt = issuedAt - 6.minutes)

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.tokenIssuedAt(issuedAt))

        then()
        assertFalse(result.getOrThrow().full)
    }

    @Test
    fun `should send the full history for a token of another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.givenBusiness()
        val token = fixture.tokenIssuedAt(fixture.now - 1.days, businessId = Uuid.random())

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, token)

        then()
        assertTrue(result.getOrThrow().full)
        coVerify(exactly = 1) { fixture.analyticsDataSource.getClientVisits(fixture.business.id, null, null) }
    }

    @Test
    fun `should send the full history for a token issued to another scope`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeUserId = Uuid.random()
        fixture.givenBusiness()
        coEvery { fixture.permissionDataSource.isMember(employeeUserId, fixture.business.id) } returns true
        val ownerToken = fixture.tokenIssuedAt(fixture.now - 1.days, employeeUserId = null)

        whenn()
        val result = fixture.sut(employeeUserId, fixture.business.id, ownerToken)

        then()
        assertTrue(result.getOrThrow().full)
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getClientVisits(fixture.business.id, employeeUserId, null)
        }
    }

    @Test
    fun `should give an employee a token of their own scope`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeUserId = Uuid.random()
        fixture.givenBusiness()
        coEvery { fixture.permissionDataSource.isMember(employeeUserId, fixture.business.id) } returns true

        whenn()
        val result = fixture.sut(employeeUserId, fixture.business.id, null)

        then()
        assertEquals(
            AnalyticsSyncToken(fixture.now, fixture.business.id, employeeUserId),
            AnalyticsSyncToken.decodeOrNull(result.getOrThrow().syncToken),
        )
    }

    @Test
    fun `should reject a token issued after now before the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val token = fixture.tokenIssuedAt(fixture.now + 1.milliseconds)

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, token)

        then()
        assertTrue(result.exceptionOrNull() is GetAnalyticsVisits.Error.SyncTokenInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should send only the recent visits for a token exactly seven days old`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.givenBusiness()
        val issuedAt = fixture.now - 7.days

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.tokenIssuedAt(issuedAt))

        then()
        val visits = result.getOrThrow()
        assertFalse(visits.full)
        assertEquals(LocalDate(2026, 5, 5), visits.visitsFrom)
    }

    @Test
    fun `should send the full history for a token older than seven days`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.givenBusiness()
        val issuedAt = fixture.now - 7.days - 1.milliseconds

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, fixture.tokenIssuedAt(issuedAt))

        then()
        val visits = result.getOrThrow()
        assertTrue(visits.full)
        assertNull(visits.visitsFrom)
        coVerify(exactly = 1) { fixture.analyticsDataSource.getClientVisits(fixture.business.id, null, null) }
    }

    @Test
    fun `should give an employee only their own visits and scheduled clients`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeUserId = Uuid.random()
        fixture.givenBusiness()
        coEvery { fixture.permissionDataSource.isMember(employeeUserId, fixture.business.id) } returns true

        whenn()
        val result = fixture.sut(employeeUserId, fixture.business.id, null)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getClientVisits(fixture.business.id, employeeUserId, null)
        }
        coVerify(exactly = 1) {
            fixture.analyticsDataSource.getScheduledClientIds(fixture.business.id, employeeUserId, fixture.now)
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
        val result = fixture.sut(stranger, fixture.business.id, null)

        then()
        assertTrue(result.exceptionOrNull() is GetAnalyticsVisits.Error.AccessDenied)
        coVerify(exactly = 0) { fixture.analyticsDataSource.getClientVisits(any(), any(), any()) }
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
        val result = fixture.sut(employeeUserId, fixture.business.id, null)

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
        coVerify(exactly = 0) { fixture.analyticsDataSource.getClientVisits(any(), any(), any()) }
    }

    @Test
    fun `should answer not found for an unknown business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(fixture.business.id) } returns null

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, null)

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
        val result = fixture.sut(fixture.ownerId, fixture.business.id, null)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should give the scale of a currency without minor units`() = runUnitTest {
        given()
        val fixture = SutFixture(currency = "JPY")
        fixture.givenBusiness()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, null)

        then()
        assertEquals("JPY", result.getOrThrow().currency)
        assertEquals(0, result.getOrThrow().scale)
    }

    @Test
    fun `should reject a token the server did not give before the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.ownerId, fixture.business.id, "garbage")

        then()
        assertTrue(result.exceptionOrNull() is GetAnalyticsVisits.Error.SyncTokenInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }
}
