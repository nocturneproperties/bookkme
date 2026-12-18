package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeReassignment
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.ReassignmentResult.NotMovedBooking
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.appointments.domain.api.operation.ReassignEmployeeBookings
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.business.domain.api.appointment.entity.AppointmentRescheduleContext
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.appointments.client.api.event.ReassignmentRole
import com.bookk.server.business.client.api.BusinessClient
import io.ktor.http.HttpStatusCode
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import library.schedule.Schedule
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ReassignEmployeeBookingsImplTest {

    private class SutFixture {
        val appointmentDataSource = mockk<AppointmentDataSource>(relaxUnitFun = true)
        val requestDataSource = mockk<AppointmentRequestDataSource>(relaxUnitFun = true)
        val settingsDataSource = mockk<AppointmentSettingsDataSource>()
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val businessClient = mockk<BusinessClient>()
        val transactionManager = mockk<TransactionManager>()
        val eventProducer = mockk<StandardEventProducer>()
        val settings = mockk<AppointmentSettings> { every { bookingGap() } returns 0.minutes }
        val sentEvents = mutableListOf<AppointmentEvent>()
        val sentInTransaction = mutableListOf<Boolean>()

        val sut = ReassignEmployeeBookingsImpl(
            appointmentDataSource,
            requestDataSource,
            settingsDataSource,
            appointmentPermissionDataSource,
            subscriptionDataSource,
            businessClient,
            transactionManager,
            eventProducer,
        )

        fun givenUpcoming(
            userId: Uuid,
            appointments: List<Appointment> = emptyList(),
            requests: List<AppointmentRequest> = emptyList(),
            toEmployeeBookings: List<BookedRange> = emptyList(),
        ) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = true, update = true, delete = false)
            coEvery {
                businessClient.getAppointmentRescheduleContext(businessId, toEmployee.id, emptyList(), false)
            } returns Result.success(AppointmentRescheduleContext(employee = toEmployee, services = emptyList()))
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { appointmentDataSource.getUpcomingIdsOfEmployeeForUpdate(businessId, from.id, any()) } returns
                appointments.map { it.id }
            coEvery { requestDataSource.getPendingIdsOfEmployeeForUpdate(businessId, from.id, any()) } returns
                requests.map { it.id }
            coEvery { appointmentDataSource.getAllByIds(any()) } returns appointments.reversed()
            coEvery { requestDataSource.getAllByIds(any()) } returns requests.reversed()
            coEvery { appointmentDataSource.getEmployeeBookings(businessId, toEmployee.id, any()) } returns
                toEmployeeBookings
            coEvery { subscriptionDataSource.getBusinessSnapshot(businessId) } returns business
            coEvery { eventProducer.send(any<AppointmentEvent>(), any()) } coAnswers {
                sentEvents += firstArg<AppointmentEvent>()
                sentInTransaction += transactionManager.isInTransaction()
            }
        }
    }

    private companion object {
        val businessId: Uuid = Uuid.random()
        val business = BusinessSnapshot.stub(id = businessId, name = "Barbershop")
        val from = EmployeeSnapshot.stub()
        val toEmployee = Employee.stub(businessId = businessId, name = "Ann", lastName = "Lee", schedule = Schedule())
        val toEmployeeSnapshot = EmployeeSnapshot(id = toEmployee.id, userId = toEmployee.userId, fullName = "Ann Lee")
        val reassignment = EmployeeReassignment(fromEmployeeId = from.id, toEmployeeId = toEmployee.id)
        val nine: Instant = Instant.parse("2099-01-01T09:00:00Z")

        fun appointmentAt(start: Instant): Appointment {
            return Appointment.stub(businessId = businessId, date = start).copy(
                employee = from,
                services = listOf(ServiceSnapshot.stub(duration = 30.minutes)),
            )
        }

        fun requestAt(start: Instant): AppointmentRequest {
            return AppointmentRequest.stub(businessId = businessId, date = start, employee = from)
        }
    }

    @Test
    fun `should move every fitting appointment and request to the other employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val appointment = appointmentAt(nine)
        val request = requestAt(nine + 60.minutes)
        fixture.givenUpcoming(userId, appointments = listOf(appointment), requests = listOf(request))

        whenn()
        val result = fixture.sut(userId, businessId, reassignment)

        then()
        val moved = result.getOrThrow()
        assertEquals(1, moved.movedAppointments)
        assertEquals(1, moved.movedRequests)
        assertTrue(moved.notMovedAppointments.isEmpty())
        assertTrue(moved.notMovedRequests.isEmpty())
        coVerify(exactly = 1) {
            fixture.appointmentDataSource.moveToEmployee(businessId, listOf(appointment.id), toEmployeeSnapshot)
        }
        coVerify(exactly = 1) {
            fixture.requestDataSource.moveToEmployee(businessId, listOf(request.id), toEmployeeSnapshot)
        }
    }

    @Test
    fun `should reject moving bookings to the same employee without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(Uuid.random(), businessId, EmployeeReassignment(from.id, from.id))

        then()
        assertTrue(result.exceptionOrNull() is ReassignEmployeeBookings.Error.SameEmployee)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a caller without the appointments update grant before asking the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            givenUpcoming(userId)
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = true, update = false, delete = false)
        }

        whenn()
        val result = fixture.sut(userId, businessId, reassignment)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.businessClient.getAppointmentRescheduleContext(any(), any(), any(), any()) }
    }

    @Test
    fun `should refuse the leaving employee moving their own bookings on a view grant`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = from.userId
        with(fixture) {
            givenUpcoming(userId)
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns
                ResourcePermission(view = true, update = false, delete = false)
        }

        whenn()
        val result = fixture.sut(userId, businessId, reassignment)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
    }

    @Test
    fun `should refuse a suspended caller`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            givenUpcoming(userId)
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } throws
                EmployeeAccessSuspended()
        }

        whenn()
        val result = fixture.sut(userId, businessId, reassignment)

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
    }

    @Test
    fun `should lock nothing when the business refuses the new employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val suspended = BusinessError(HttpStatusCode.UnprocessableEntity.value, 200033, "Employee is suspended")
        with(fixture) {
            givenUpcoming(userId)
            coEvery {
                businessClient.getAppointmentRescheduleContext(businessId, toEmployee.id, emptyList(), false)
            } returns
                Result.failure(suspended)
        }

        whenn()
        val result = fixture.sut(userId, businessId, reassignment)

        then()
        assertEquals(suspended, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.settingsDataSource.getForUpdate(any()) }
    }

    @Test
    fun `should return not found when the business settings do not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            givenUpcoming(userId)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns null
        }

        whenn()
        val result = fixture.sut(userId, businessId, reassignment)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should take every lock before checking the grant again and reading`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        fixture.givenUpcoming(userId, appointments = listOf(appointmentAt(nine)), requests = listOf(requestAt(nine)))

        whenn()
        fixture.sut(userId, businessId, reassignment)

        then()
        coVerifyOrder {
            fixture.appointmentPermissionDataSource.getPermission(userId, businessId)
            fixture.businessClient.getAppointmentRescheduleContext(any(), any(), any(), any())
            fixture.settingsDataSource.getForUpdate(businessId)
            fixture.appointmentDataSource.getUpcomingIdsOfEmployeeForUpdate(businessId, from.id, any())
            fixture.requestDataSource.getPendingIdsOfEmployeeForUpdate(businessId, from.id, any())
            fixture.appointmentPermissionDataSource.getPermission(userId, businessId)
            fixture.appointmentDataSource.getAllByIds(any())
            fixture.requestDataSource.getAllByIds(any())
            fixture.appointmentDataSource.getEmployeeBookings(businessId, toEmployee.id, any())
            fixture.subscriptionDataSource.getBusinessSnapshot(businessId)
            fixture.appointmentDataSource.moveToEmployee(any(), any(), any())
            fixture.requestDataSource.moveToEmployee(any(), any(), any())
        }
    }

    @Test
    fun `should keep an appointment outside the new employee's schedule and say why`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val fits = appointmentAt(nine)
        val outside = appointmentAt(nine + 120.minutes)
        with(fixture) {
            givenUpcoming(userId, appointments = listOf(fits, outside))
            every { settings.requireBookable(outside.date, any(), toEmployee.schedule) } throws
                BookingScheduleError.EmployeeTimeNotAllowed(emptyList())
        }

        whenn()
        val result = fixture.sut(userId, businessId, reassignment).getOrThrow()

        then()
        assertEquals(1, result.movedAppointments)
        assertEquals(
            listOf(NotMovedBooking(outside.id, AppointmentErrorCodes.EMPLOYEE_TIME_NOT_ALLOWED)),
            result.notMovedAppointments,
        )
        coVerify(exactly = 1) { fixture.appointmentDataSource.moveToEmployee(businessId, listOf(fits.id), any()) }
    }

    @Test
    fun `should keep the appointments and requests ending after the new employee leaves and say why`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val before = appointmentAt(nine)
        val after = appointmentAt(nine + 120.minutes)
        val requestAfter = requestAt(nine + 240.minutes)
        val leaving = toEmployee.copy(leavesAt = nine + 60.minutes)
        with(fixture) {
            givenUpcoming(userId, appointments = listOf(before, after), requests = listOf(requestAfter))
            coEvery {
                businessClient.getAppointmentRescheduleContext(businessId, toEmployee.id, emptyList(), false)
            } returns Result.success(AppointmentRescheduleContext(employee = leaving, services = emptyList()))
        }

        whenn()
        val result = fixture.sut(userId, businessId, reassignment).getOrThrow()

        then()
        assertEquals(1, result.movedAppointments)
        assertEquals(
            listOf(NotMovedBooking(after.id, AppointmentErrorCodes.EMPLOYEE_LEAVING)),
            result.notMovedAppointments,
        )
        assertEquals(
            listOf(NotMovedBooking(requestAfter.id, AppointmentErrorCodes.EMPLOYEE_LEAVING)),
            result.notMovedRequests,
        )
    }

    @Test
    fun `should keep an appointment that overlaps the new employee's booking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val clashing = appointmentAt(nine)
        val booked = BookedRange.stub(start = nine + 15.minutes, end = nine + 45.minutes)
        fixture.givenUpcoming(userId, appointments = listOf(clashing), toEmployeeBookings = listOf(booked))

        whenn()
        val result = fixture.sut(userId, businessId, reassignment).getOrThrow()

        then()
        assertEquals(0, result.movedAppointments)
        assertEquals(
            listOf(NotMovedBooking(clashing.id, AppointmentErrorCodes.EMPLOYEE_BUSY)),
            result.notMovedAppointments,
        )
    }

    @Test
    fun `should count the appointments just moved when checking the later ones`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val first = appointmentAt(nine)
        val overlapping = appointmentAt(nine + 15.minutes)
        fixture.givenUpcoming(userId, appointments = listOf(first, overlapping))

        whenn()
        val result = fixture.sut(userId, businessId, reassignment).getOrThrow()

        then()
        assertEquals(1, result.movedAppointments)
        assertEquals(
            listOf(NotMovedBooking(overlapping.id, AppointmentErrorCodes.EMPLOYEE_BUSY)),
            result.notMovedAppointments,
        )
        coVerify(exactly = 1) { fixture.appointmentDataSource.moveToEmployee(businessId, listOf(first.id), any()) }
    }

    @Test
    fun `should keep a request that overlaps an appointment just moved, while requests never block each other`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val appointment = appointmentAt(nine)
            val clashing = requestAt(nine)
            val first = requestAt(nine + 120.minutes)
            val sameTime = requestAt(nine + 120.minutes)
            fixture.givenUpcoming(
                userId,
                appointments = listOf(appointment),
                requests = listOf(clashing, first, sameTime),
            )

            whenn()
            val result = fixture.sut(userId, businessId, reassignment).getOrThrow()

            then()
            assertEquals(2, result.movedRequests)
            assertEquals(
                listOf(NotMovedBooking(clashing.id, AppointmentErrorCodes.EMPLOYEE_BUSY)),
                result.notMovedRequests,
            )
        }

    @Test
    fun `should check the bookings in date order`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val earlier = appointmentAt(nine)
        val later = appointmentAt(nine + 15.minutes)
        fixture.givenUpcoming(userId, appointments = listOf(earlier, later))

        whenn()
        val result = fixture.sut(userId, businessId, reassignment).getOrThrow()

        then()
        assertEquals(listOf(later.id), result.notMovedAppointments.map { it.id })
    }

    @Test
    fun `should tell everyone each moved appointment and request concerns`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val appointment = appointmentAt(nine)
        val request = requestAt(nine + 60.minutes)
        fixture.givenUpcoming(userId, appointments = listOf(appointment), requests = listOf(request))

        whenn()
        fixture.sut(userId, businessId, reassignment)

        then()
        val reassigned = fixture.sentEvents.filterIsInstance<AppointmentEvent.Reassigned>()
        val expectedRecipients = listOf(
            ReassignmentRole.CLIENT to appointment.client.userId,
            ReassignmentRole.EMPLOYEE to toEmployee.userId,
            ReassignmentRole.PREVIOUS_EMPLOYEE to from.userId,
        )
        assertEquals(expectedRecipients, reassigned.map { it.role to it.recipientUserId })
        assertTrue(reassigned.all { it.appointmentId == appointment.id && it.businessName == "Barbershop" })
        val resolved = fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestResolved>().single()
        assertEquals(from.userId, resolved.employeeUserId)
        assertEquals(
            toEmployee.userId,
            fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestCreated>().single().employeeUserId,
        )
        val updated = fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestUpdated>().single()
        assertEquals(request.id, updated.requestId)
        assertTrue(updated.employeeChanged)
        assertTrue(fixture.sentInTransaction.all { it })
    }

    @Test
    fun `should tell nobody about bookings that were not moved`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val clashing = appointmentAt(nine)
        val booked = BookedRange.stub(start = nine, end = nine + 30.minutes)
        fixture.givenUpcoming(userId, appointments = listOf(clashing), toEmployeeBookings = listOf(booked))

        whenn()
        fixture.sut(userId, businessId, reassignment)

        then()
        assertTrue(fixture.sentEvents.isEmpty())
    }

    @Test
    fun `should answer an empty result when the employee holds nothing upcoming`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        fixture.givenUpcoming(userId)

        whenn()
        val result = fixture.sut(userId, businessId, reassignment).getOrThrow()

        then()
        assertEquals(0, result.movedAppointments)
        assertEquals(0, result.movedRequests)
        coVerify(exactly = 0) { fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any()) }
    }

    @Test
    fun `should move nothing when the business is no longer known`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            givenUpcoming(userId, appointments = listOf(appointmentAt(nine)))
            coEvery { subscriptionDataSource.getBusinessSnapshot(businessId) } returns null
        }

        whenn()
        val result = fixture.sut(userId, businessId, reassignment)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.appointmentDataSource.moveToEmployee(any(), any(), any()) }
    }
}
