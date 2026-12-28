package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatusError
import com.bookk.appointments.domain.api.entity.AppointmentRequestUpdate
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BookingConflictError
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.RequestedService
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.appointments.domain.api.entity.TimeSlot
import com.bookk.appointments.domain.api.operation.UpdateAppointmentRequest
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.business.domain.api.appointment.entity.AppointmentRescheduleContext
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.service.entity.Service
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.business.client.api.BusinessClient
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.datetime.TimeZone
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import library.schedule.Schedule
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateAppointmentRequestImplTest {

    private class SutFixture {
        val requestDataSource = mockk<AppointmentRequestDataSource>()
        val appointmentDataSource = mockk<AppointmentDataSource> {
            coEvery { getEmployeeBookings(any(), any(), any()) } returns emptyList()
        }
        val settingsDataSource = mockk<AppointmentSettingsDataSource>()
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val requestConflicts = mockk<RequestConflicts> {
            coEvery { attachTo(any<AppointmentRequest>()) } answers { firstArg() }
        }
        val businessClient = mockk<BusinessClient>()
        val transactionManager = mockk<TransactionManager>()
        val eventProducer = mockk<StandardEventProducer>()
        val settings = mockk<AppointmentSettings> { every { bookingGap() } returns 0.minutes }
        val sentEvents = mutableListOf<AppointmentEvent>()
        val sentInTransaction = mutableListOf<Boolean>()

        val sut = UpdateAppointmentRequestImpl(
            requestDataSource,
            appointmentDataSource,
            settingsDataSource,
            appointmentPermissionDataSource,
            subscriptionDataSource,
            requestConflicts,
            businessClient,
            transactionManager,
            eventProducer,
        )

        fun givenValidUpdate(
            userId: Uuid,
            stored: AppointmentRequest,
            permission: ResourcePermission = ResourcePermission(view = false, update = true, delete = false),
        ) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(stored.id) } returns stored
            coEvery { requestDataSource.getForUpdate(stored.id) } returns stored
            coEvery { settingsDataSource.getForUpdate(stored.businessId) } returns settings
            coEvery { appointmentPermissionDataSource.getPermission(userId, stored.businessId) } returns permission
            coEvery {
                businessClient.getAppointmentRescheduleContext(stored.businessId, stored.employee.id, any(), true)
            } returns
                Result.success(AppointmentRescheduleContext(employee = sameEmployee(stored), services = emptyList()))
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.update(any()) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(stored.businessId) } returns
                BusinessSnapshot.stub(id = stored.businessId, name = "Barbershop", timeZone = TimeZone.UTC)
            coEvery { eventProducer.send(any<AppointmentEvent>(), any()) } coAnswers {
                sentEvents += firstArg<AppointmentEvent>()
                sentInTransaction += transactionManager.isInTransaction()
            }
        }

        fun givenNewEmployee(stored: AppointmentRequest, newEmployee: Employee) {
            coEvery {
                businessClient.getAppointmentRescheduleContext(stored.businessId, newEmployee.id, any(), false)
            } returns Result.success(AppointmentRescheduleContext(employee = newEmployee, services = emptyList()))
        }
    }

    private companion object {
        val futureDate: Instant = Instant.parse("2099-01-01T10:00:00Z")
        val laterDate: Instant = Instant.parse("2099-01-02T10:00:00Z")
        val employeeSchedule = Schedule()

        fun pending(): AppointmentRequest {
            return AppointmentRequest.stub(date = futureDate)
        }

        fun sameEmployee(stored: AppointmentRequest): Employee {
            return Employee.stub(
                id = stored.employee.id,
                businessId = stored.businessId,
                userId = stored.employee.userId,
                schedule = employeeSchedule,
            )
        }

        fun keepingEverything(stored: AppointmentRequest, date: Instant = laterDate): AppointmentRequestUpdate {
            return AppointmentRequestUpdate(
                id = stored.id,
                date = date,
                employeeId = stored.employee.id,
                services = stored.services.map { RequestedService(serviceId = it.id, count = 1) },
            )
        }
    }

    @Test
    fun `should move the request keeping the stored client's note, client, business, employee and services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        val edited = result.getOrThrow()
        assertEquals(laterDate, edited.date)
        assertEquals(stored.note, edited.note)
        assertEquals(stored.client, edited.client)
        assertEquals(stored.businessId, edited.businessId)
        assertEquals(stored.employee, edited.employee)
        assertEquals(stored.services, edited.services)
        assertEquals(AppointmentRequestStatus.PENDING, edited.status)
        coVerify(exactly = 1) { fixture.requestDataSource.update(edited) }
    }

    @Test
    fun `should return the edited request with the appointments still blocking it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        val blocking = Appointment.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { requestConflicts.attachTo(stored) } returns stored.copy(conflicts = listOf(blocking))
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored, date = stored.date))

        then()
        assertEquals(listOf(blocking), result.getOrThrow().conflicts)
        coVerify(exactly = 1) { fixture.requestDataSource.update(stored) }
    }

    @Test
    fun `should keep the stored price of a service already on the request and resolve only added ones`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val storedService = ServiceSnapshot.stub(price = Money.parse("USD 10"))
            val stored = pending().copy(services = listOf(storedService))
            val added = Service.stub(price = Money.parse("USD 25"))
            val update = keepingEverything(stored).copy(
                services = listOf(
                    RequestedService(serviceId = storedService.id, count = 2),
                    RequestedService(serviceId = added.id, count = 1),
                ),
            )
            with(fixture) {
                givenValidUpdate(userId, stored)
                coEvery {
                    businessClient.getAppointmentRescheduleContext(
                        stored.businessId,
                        stored.employee.id,
                        listOf(added.id),
                        true,
                    )
                } returns Result.success(
                    AppointmentRescheduleContext(employee = sameEmployee(stored), services = listOf(added)),
                )
            }

            whenn()
            val result = fixture.sut(userId, update)

            then()
            val services = result.getOrThrow().services
            assertEquals(listOf(storedService, storedService), services.take(2))
            assertEquals(added.id, services.last().id)
            assertEquals(Money.parse("USD 25"), services.last().price)
        }

    @Test
    fun `should give the request to a newly assigned employee resolved from the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        val newEmployee = Employee.stub(businessId = stored.businessId, name = "Ann", lastName = "Lee")
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee)
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        assertEquals(
            EmployeeSnapshot(id = newEmployee.id, userId = newEmployee.userId, fullName = "Ann Lee"),
            result.getOrThrow().employee,
        )
    }

    @Test
    fun `should refuse giving the request to an employee who leaves before it ends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        val newEmployee = Employee.stub(businessId = stored.businessId, leavesAt = laterDate)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee)
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointmentRequest.Error.EmployeeLeaving)
        coVerify(exactly = 0) { fixture.requestDataSource.update(any()) }
    }

    @Test
    fun `should refuse moving the request to a time after the kept employee leaves`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)
        coEvery {
            fixture.businessClient.getAppointmentRescheduleContext(stored.businessId, stored.employee.id, any(), true)
        } returns Result.success(
            AppointmentRescheduleContext(employee = sameEmployee(stored).copy(leavesAt = futureDate), emptyList()),
        )

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointmentRequest.Error.EmployeeLeaving)
        coVerify(exactly = 0) { fixture.requestDataSource.update(any()) }
    }

    @Test
    fun `should not write when the business cannot resolve the change`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        val update = keepingEverything(stored).copy(employeeId = Uuid.random())
        val employeeNotFound = Error.NotFound()
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { businessClient.getAppointmentRescheduleContext(any(), update.employeeId, any(), false) } returns
                Result.failure(employeeNotFound)
        }

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(employeeNotFound, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.settingsDataSource.getForUpdate(any()) }
        coVerify(exactly = 0) { fixture.requestDataSource.update(any()) }
    }

    @Test
    fun `should reject an empty service selection without opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = pending()

        whenn()
        val result = fixture.sut(Uuid.random(), keepingEverything(stored).copy(services = emptyList()))

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointmentRequest.Error.InvalidServiceSelection)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should reject a service selection with a non-positive count`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = pending()
        val services = listOf(RequestedService(serviceId = stored.services.single().id, count = 0))

        whenn()
        val result = fixture.sut(Uuid.random(), keepingEverything(stored).copy(services = services))

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointmentRequest.Error.InvalidServiceSelection)
    }

    @Test
    fun `should reject a service selection listing the same service twice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = pending()
        val serviceId = stored.services.single().id
        val services = listOf(RequestedService(serviceId, 1), RequestedService(serviceId, 2))

        whenn()
        val result = fixture.sut(Uuid.random(), keepingEverything(stored).copy(services = services))

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointmentRequest.Error.InvalidServiceSelection)
    }

    @Test
    fun `should return not found when the request does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = pending()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.get(stored.id) } returns null
        }

        whenn()
        val result = fixture.sut(Uuid.random(), keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should return not allowed when a view-only caller edits another employee's request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored, ResourcePermission(view = true, update = false, delete = false))

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.requestDataSource.update(any()) }
    }

    @Test
    fun `should let a view-only employee edit their own request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = pending()
        val userId = stored.employee.userId
        fixture.givenValidUpdate(userId, stored, ResourcePermission(view = true, update = false, delete = false))

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should return failure when the caller is a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { appointmentPermissionDataSource.getPermission(userId, stored.businessId) } throws
                EmployeeAccessSuspended()
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
    }

    @Test
    fun `should not edit an approved request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending().copy(status = AppointmentRequestStatus.APPROVED)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is AppointmentRequestStatusError.AlreadyApproved)
    }

    @Test
    fun `should not edit a declined request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending().copy(status = AppointmentRequestStatus.DECLINED)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is AppointmentRequestStatusError.AlreadyDeclined)
    }

    @Test
    fun `should not move a request into the past`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored, date = Instant.parse("2020-01-01T10:00:00Z")))

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointmentRequest.Error.DateInThePastNotAllowed)
        coVerify(exactly = 0) { fixture.requestDataSource.update(any()) }
    }

    @Test
    fun `should return not found when the business settings do not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { settingsDataSource.getForUpdate(stored.businessId) } returns null
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should return a conflict when the request changed while the change was resolved`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { requestDataSource.getForUpdate(stored.id) } returns stored.copy(note = "Changed meanwhile")
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is Error.TransactionConflict)
        coVerify(exactly = 0) { fixture.requestDataSource.update(any()) }
    }

    @Test
    fun `should lock the settings, then the request, before checking again and writing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)

        whenn()
        fixture.sut(userId, keepingEverything(stored))

        then()
        coVerifyOrder {
            fixture.requestDataSource.get(stored.id)
            fixture.appointmentPermissionDataSource.getPermission(userId, stored.businessId)
            fixture.businessClient.getAppointmentRescheduleContext(any(), any(), any(), any())
            fixture.settingsDataSource.getForUpdate(stored.businessId)
            fixture.requestDataSource.getForUpdate(stored.id)
            fixture.appointmentPermissionDataSource.getPermission(userId, stored.businessId)
            fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any())
            fixture.subscriptionDataSource.getBusinessSnapshot(stored.businessId)
            fixture.requestDataSource.update(any())
        }
    }

    @Test
    fun `should check the slot against the business and the employee's schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        with(fixture) {
            givenValidUpdate(userId, stored)
            every { settings.requireBookable(any(), any(), employeeSchedule) } throws
                BookingScheduleError.EmployeeTimeNotAllowed(emptyList())
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.EmployeeTimeNotAllowed)
        coVerify(exactly = 0) { fixture.requestDataSource.update(any()) }
    }

    @Test
    fun `should not move a request onto another booking of the employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { appointmentDataSource.getEmployeeBookings(stored.businessId, stored.employee.id, any()) } returns
                listOf(BookedRange.stub(start = laterDate, end = laterDate + 30.minutes))
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        val busy = result.exceptionOrNull() as BookingConflictError.EmployeeBusy
        assertEquals(listOf(TimeSlot(laterDate, laterDate + 30.minutes)), busy.conflicts)
        coVerify(exactly = 0) { fixture.requestDataSource.update(any()) }
    }

    @Test
    fun `should only check the business schedule when the slot does not move`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored, date = stored.date))

        then()
        assertTrue(result.isSuccess)
        verify(exactly = 1) { fixture.settings.requireBookable(stored.date, any(), null) }
        coVerify(exactly = 0) { fixture.businessClient.getAppointmentRescheduleContext(any(), any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any()) }
    }

    @Test
    fun `should tell the client the new time of their request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending().copy(services = listOf(ServiceSnapshot.stub(name = "Haircut")))
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val edited = fixture.sut(userId, keepingEverything(stored)).getOrThrow()

        then()
        val updated = fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestUpdated>().single()
        assertEquals(stored.client.userId, updated.clientUserId)
        assertEquals(stored.id, updated.requestId)
        assertEquals(stored.businessId, updated.businessId)
        assertEquals(edited.date, updated.from)
        assertEquals(edited.dateEnd, updated.to)
        assertEquals(TimeZone.UTC, updated.timeZone)
        assertEquals("Barbershop", updated.businessName)
        assertEquals(listOf("Haircut"), updated.serviceNames)
        assertEquals(futureDate, updated.previousFrom)
        assertFalse(updated.servicesChanged)
        assertFalse(updated.employeeChanged)
        assertTrue(fixture.sentEvents.none { it is AppointmentEvent.RequestCreated })
        assertTrue(fixture.sentEvents.none { it is AppointmentEvent.RequestResolved })
        assertTrue(fixture.sentInTransaction.all { it })
    }

    @Test
    fun `should tell the client which services their request now includes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored, date = stored.date).copy(
            services = stored.services.map { RequestedService(serviceId = it.id, count = 2) },
        )

        whenn()
        fixture.sut(userId, update)

        then()
        val updated = fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestUpdated>().single()
        assertTrue(updated.servicesChanged)
        assertFalse(updated.employeeChanged)
        assertEquals(futureDate, updated.from)
        assertEquals(futureDate, updated.previousFrom)
    }

    @Test
    fun `should tell nobody when the edit changes nothing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored, date = stored.date))

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.sentEvents.none { it is AppointmentEvent.RequestUpdated })
    }

    @Test
    fun `should mark the request as edited when the edit changes its booking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)
        val before = Clock.System.now()

        whenn()
        val edited = fixture.sut(userId, keepingEverything(stored)).getOrThrow()

        then()
        val editedAt = edited.editedAt
        assertTrue(editedAt != null && editedAt in before..Clock.System.now())
        coVerify(exactly = 1) { fixture.requestDataSource.update(match { it.editedAt == editedAt }) }
    }

    @Test
    fun `should keep the edit time when the edit changes nothing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val previousEdit = Instant.parse("2098-12-31T10:00:00Z")
        val stored = pending().copy(editedAt = previousEdit)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val edited = fixture.sut(userId, keepingEverything(stored, date = stored.date)).getOrThrow()

        then()
        assertEquals(previousEdit, edited.editedAt)
    }

    @Test
    fun `should not tell a client who edited their own request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = pending()
        val clientUserId = stored.client.userId
        fixture.givenValidUpdate(clientUserId, stored)

        whenn()
        val result = fixture.sut(clientUserId, keepingEverything(stored))

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.sentEvents.none { it is AppointmentEvent.RequestUpdated })
    }

    @Test
    fun `should tell the business the client has a visit until the edited request ends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val edited = fixture.sut(userId, keepingEverything(stored)).getOrThrow()

        then()
        val visit = fixture.sentEvents.filterIsInstance<AppointmentEvent.ClientVisitBooked>().single()
        assertEquals(stored.client.id, visit.clientId)
        assertEquals(edited.dateEnd, visit.visitEnd)
    }

    @Test
    fun `should move the request's pushes from the previous employee to the new one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee)
        }

        whenn()
        fixture.sut(userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        val resolved = fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestResolved>().single()
        assertEquals(stored.id, resolved.requestId)
        assertEquals(stored.employee.userId, resolved.employeeUserId)
        val created = fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestCreated>().single()
        assertEquals(newEmployee.userId, created.employeeUserId)
        assertEquals(stored.client.userId, created.clientUserId)
        assertEquals(stored.id, created.requestId)
        assertTrue(fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestUpdated>().single().employeeChanged)
    }

    @Test
    fun `should send no resolved push for a previous employee whose account was erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending().let { it.copy(employee = it.employee.copy(erased = true)) }
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee)
        }

        whenn()
        fixture.sut(userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        assertTrue(fixture.sentEvents.none { it is AppointmentEvent.RequestResolved })
        assertEquals(1, fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestCreated>().size)
    }

    @Test
    fun `should not tell the new employee who took the request themselves`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = pending()
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(newEmployee.userId, stored)
            givenNewEmployee(stored, newEmployee)
        }

        whenn()
        fixture.sut(newEmployee.userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        assertTrue(fixture.sentEvents.none { it is AppointmentEvent.RequestCreated })
        assertEquals(1, fixture.sentEvents.filterIsInstance<AppointmentEvent.RequestResolved>().size)
    }

    @Test
    fun `should not write when the business of the request is no longer known`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { subscriptionDataSource.getBusinessSnapshot(stored.businessId) } returns null
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.requestDataSource.update(any()) }
        assertTrue(fixture.sentEvents.isEmpty())
    }

    @Test
    fun `should let staff edit a pending request while online booking is paused`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)
        every { fixture.settings.onlineBookingPaused } returns true

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertEquals(laterDate, result.getOrThrow().date)
    }

    @Test
    fun `should let staff edit a pending request past the clients' booking limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)
        every { fixture.settings.maxBookingDaysAhead } returns 1
        every { fixture.settings.isWithinBookingWindow(any<Instant>(), any()) } returns false

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertEquals(laterDate, result.getOrThrow().date)
    }

    @Test
    fun `should let staff edit a pending request inside the clients' booking notice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = pending()
        fixture.givenValidUpdate(userId, stored)
        every { fixture.settings.minBookingNoticeMinutes } returns 10_080
        every { fixture.settings.isWithinBookingNotice(any(), any()) } returns true

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertEquals(laterDate, result.getOrThrow().date)
    }
}
