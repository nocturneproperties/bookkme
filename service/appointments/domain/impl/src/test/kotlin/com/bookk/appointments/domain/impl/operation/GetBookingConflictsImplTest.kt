package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BookingConflictPage
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.Page
import com.bookk.core.domain.entity.PageCursor
import com.bookk.core.domain.entity.PageError
import com.bookk.core.test.TestClock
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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetBookingConflictsImplTest {

    private class SutFixture {
        val requestDataSource = mockk<AppointmentRequestDataSource>()
        val appointmentDataSource = mockk<AppointmentDataSource>()
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val settingsDataSource = mockk<AppointmentSettingsDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val clock = TestClock(Instant.parse("2030-06-03T08:00:00Z"))
        val sut = GetBookingConflictsImpl(
            requestDataSource,
            appointmentDataSource,
            appointmentPermissionDataSource,
            settingsDataSource,
            transactionManager,
            clock,
        )
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val employee = EmployeeSnapshot.stub()
        val morning = Instant.parse("2030-06-03T10:00:00Z")

        fun allowView(breakInMinutes: Int = 0) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = true, update = false, delete = false)
            coEvery { settingsDataSource.get(businessId) } returns
                AppointmentSettings.stub(businessId).copy(inBetweenBreakInMinutes = breakInMinutes)
        }

        fun request(at: Instant, of: EmployeeSnapshot = employee): AppointmentRequest {
            return AppointmentRequest.stub(businessId = businessId, date = at, employee = of)
        }

        fun appointment(at: Instant, of: EmployeeSnapshot = employee): Appointment {
            return Appointment.stub(businessId = businessId, date = at).copy(employee = of)
        }

        fun stubBlocked(requests: Page<AppointmentRequest>, appointments: List<Appointment> = emptyList()) {
            coEvery { requestDataSource.getBlockedPage(businessId, any(), any(), any(), any()) } returns requests
            coEvery { appointmentDataSource.getBlocking(businessId, requests.items, any()) } returns appointments
        }

        suspend fun conflicts(
            limit: Int? = null,
            cursor: String? = null,
            employee: Uuid? = null,
        ): Result<BookingConflictPage> {
            return sut(userId, businessId, employee, limit, cursor)
        }
    }

    @Test
    fun `should return each blocked request with the appointments of its employee that block it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val otherEmployee = EmployeeSnapshot.stub()
        val first = fixture.request(fixture.morning)
        val second = fixture.request(fixture.morning + 20.minutes)
        val ofOther = fixture.request(fixture.morning + 120.minutes, of = otherEmployee)
        val blockingBoth = fixture.appointment(fixture.morning + 25.minutes)
        val blockingOther = fixture.appointment(fixture.morning + 130.minutes, of = otherEmployee)
        with(fixture) {
            allowView()
            stubBlocked(Page(listOf(first, second, ofOther), next = null), listOf(blockingBoth, blockingOther))
        }

        whenn()
        val result = fixture.conflicts()

        then()
        val conflicts = result.getOrThrow().data
        assertEquals(listOf(first, second, ofOther), conflicts.map { it.request })
        val expectedAppointments = listOf(listOf(blockingBoth), listOf(blockingBoth), listOf(blockingOther))
        assertEquals(expectedAppointments, conflicts.map { it.appointments })
        assertNull(result.getOrThrow().nextCursor)
    }

    @Test
    fun `should count an appointment within the business's break as blocking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = fixture.request(fixture.morning)
        val afterBreak = fixture.appointment(fixture.morning + 45.minutes)
        val withinBreak = fixture.appointment(fixture.morning + 40.minutes)
        with(fixture) {
            allowView(breakInMinutes = 15)
            stubBlocked(Page(listOf(request), next = null), listOf(withinBreak, afterBreak))
        }

        whenn()
        val result = fixture.conflicts()

        then()
        assertEquals(listOf(withinBreak), result.getOrThrow().data.single().appointments)
        coVerify(exactly = 1) {
            fixture.appointmentDataSource.getBlocking(fixture.businessId, listOf(request), 15.minutes)
        }
    }

    @Test
    fun `should read the employee's blocked requests that end after now by the requested page`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val after = PageCursor(after = fixture.morning, id = Uuid.random())
        with(fixture) {
            allowView(breakInMinutes = 10)
            stubBlocked(Page(emptyList(), next = null))
        }

        whenn()
        val result = fixture.conflicts(limit = 20, cursor = after.encode(), employee = fixture.employee.id)

        then()
        assertTrue(result.getOrThrow().data.isEmpty())
        coVerify(exactly = 1) {
            fixture.requestDataSource.getBlockedPage(
                fixture.businessId,
                fixture.employee.id,
                fixture.clock.now,
                10.minutes,
                match { it.limit == 20 && it.after == after },
            )
        }
    }

    @Test
    fun `should give the cursor of the next page`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = fixture.request(fixture.morning)
        val next = PageCursor(after = request.date, id = request.id)
        with(fixture) {
            allowView()
            stubBlocked(Page(listOf(request), next = next), listOf(fixture.appointment(fixture.morning)))
        }

        whenn()
        val result = fixture.conflicts(limit = 1)

        then()
        assertEquals(next.encode(), result.getOrThrow().nextCursor)
    }

    @Test
    fun `should return failure for a limit out of range without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.conflicts(limit = 101)

        then()
        assertTrue(result.exceptionOrNull() is PageError.LimitInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure for a broken cursor without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.conflicts(cursor = "not a cursor")

        then()
        assertTrue(result.exceptionOrNull() is PageError.CursorInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when the caller has no appointments view grant`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns
                ResourcePermission.NONE
        }

        whenn()
        val result = fixture.conflicts()

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.requestDataSource.getBlockedPage(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `should return failure when the caller is a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } throws
                EmployeeAccessSuspended()
        }

        whenn()
        val result = fixture.conflicts()

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
    }

    @Test
    fun `should return not found for a business that doesn't take appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            allowView()
            coEvery { settingsDataSource.get(businessId) } returns null
        }

        whenn()
        val result = fixture.conflicts()

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.requestDataSource.getBlockedPage(any(), any(), any(), any(), any()) }
    }
}
