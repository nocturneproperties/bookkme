package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentCompletedBy
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.AppointmentStatusError
import com.bookk.appointments.domain.api.entity.AppointmentUpdate
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BookingConflictError
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.ClientSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.PriceAdjustment
import com.bookk.appointments.domain.api.entity.RequestedService
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.appointments.domain.api.entity.TimeSlot
import com.bookk.appointments.domain.api.operation.UpdateAppointment
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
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
import com.bookk.server.appointments.client.api.event.ReassignmentRole
import com.bookk.server.business.client.api.BusinessClient
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import library.schedule.DayOffRange
import library.schedule.Schedule
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateAppointmentImplTest {

    private class SutFixture {
        val appointmentDataSource = mockk<AppointmentDataSource> {
            coEvery { getEmployeeBookings(any(), any(), any()) } returns emptyList()
        }
        val settingsDataSource = mockk<AppointmentSettingsDataSource>()
        val statsDataSource = mockk<ClientAppointmentStatsDataSource>(relaxUnitFun = true)
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val businessClient = mockk<BusinessClient>()
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val settings = mockk<AppointmentSettings> { every { bookingGap() } returns 0.minutes }
        val eventProducer = mockk<StandardEventProducer>()
        val sentEvents = mutableListOf<AppointmentEvent>()
        val sentInTransaction = mutableListOf<Boolean>()

        val sut = UpdateAppointmentImpl(
            appointmentDataSource,
            settingsDataSource,
            statsDataSource,
            appointmentPermissionDataSource,
            subscriptionDataSource,
            businessClient,
            transactionManager,
            eventProducer,
        )

        fun givenValidUpdate(
            userId: Uuid,
            stored: Appointment,
            permission: ResourcePermission = ResourcePermission(view = false, update = true, delete = false),
        ) {
            transactionManager.mockTransaction()
            coEvery { appointmentDataSource.get(stored.id) } returns stored
            coEvery { appointmentDataSource.getForUpdate(stored.id) } returns stored
            coEvery { settingsDataSource.getForUpdate(stored.businessId) } returns settings
            coEvery {
                businessClient.getAppointmentRescheduleContext(stored.businessId, stored.employee.id, emptyList(), true)
            } returns
                Result.success(AppointmentRescheduleContext(employee = sameEmployee(stored), services = emptyList()))
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { appointmentPermissionDataSource.getPermission(userId, stored.businessId) } returns permission
            coEvery { appointmentDataSource.reopen(stored.id) } just runs
            coEvery { appointmentDataSource.update(any<Appointment>()) } answers { firstArg() }
            coEvery {
                subscriptionDataSource.getBusinessSnapshot(stored.businessId)
            } returns BusinessSnapshot.stub(id = stored.businessId)
            coEvery { eventProducer.send(any<AppointmentEvent>(), any()) } coAnswers {
                sentEvents += firstArg<AppointmentEvent>()
                sentInTransaction += transactionManager.isInTransaction()
            }
        }

        fun givenNewEmployee(stored: Appointment, newEmployee: Employee, business: BusinessSnapshot) {
            coEvery {
                businessClient.getAppointmentRescheduleContext(stored.businessId, newEmployee.id, emptyList(), false)
            } returns Result.success(AppointmentRescheduleContext(employee = newEmployee, services = emptyList()))
            coEvery { subscriptionDataSource.getBusinessSnapshot(stored.businessId) } returns business
        }

        fun reassignmentRecipients(): List<Pair<ReassignmentRole, Uuid>> {
            return sentEvents.filterIsInstance<AppointmentEvent.Reassigned>().map { it.role to it.recipientUserId }
        }

        fun changeNotices(): List<AppointmentEvent.Changed> {
            return sentEvents.filterIsInstance<AppointmentEvent.Changed>()
        }
    }

    private val futureDate = Instant.parse("2099-01-01T00:00:00Z")

    private companion object {
        val employeeSchedule = Schedule().copy(
            dayOffs = listOf(DayOffRange(LocalDate(2099, 1, 1), LocalDate(2099, 1, 1))),
        )

        fun sameEmployee(stored: Appointment): Employee {
            return Employee.stub(
                id = stored.employee.id,
                businessId = stored.businessId,
                userId = stored.employee.userId,
                name = "Renamed",
                schedule = employeeSchedule,
            )
        }
    }
    private val laterDate = Instant.parse("2099-01-02T00:00:00Z")

    private fun keepingEverything(stored: Appointment, date: Instant = laterDate) = AppointmentUpdate(
        id = stored.id,
        date = date,
        note = "Updated note",
        employeeId = stored.employee.id,
        services = stored.services.map { RequestedService(serviceId = it.id, count = 1) },
    )

    @Test
    fun `should reschedule keeping the stored employee, services, client and business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored)

        whenn()
        val result = fixture.sut(userId, update)

        then()
        val expected = stored.copy(date = laterDate, note = "Updated note")
        assertEquals(expected, result.getOrNull())
        coVerify(exactly = 1) { fixture.appointmentDataSource.update(expected) }
        coVerify(exactly = 1) {
            fixture.businessClient.getAppointmentRescheduleContext(
                stored.businessId,
                stored.employee.id,
                emptyList(),
                true,
            )
        }
    }

    @Test
    fun `should keep the client's note when staff edit the appointment's note`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate, clientNote = "Please call on arrival")
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertEquals("Updated note", result.getOrThrow().note)
        assertEquals("Please call on arrival", result.getOrThrow().clientNote)
    }

    @Test
    fun `should return the stored appointment rather than the request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val persisted = stored.copy(note = "Persisted note")
        fixture.givenValidUpdate(userId, stored)
        coEvery { fixture.appointmentDataSource.update(any<Appointment>()) } returns persisted

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertEquals(persisted, result.getOrNull())
    }

    @Test
    fun `should keep the stored price of a service already on the appointment and repeat it per count`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val storedService = ServiceSnapshot.stub().copy(price = Money.parse("USD 40"))
        val stored = Appointment.stub(date = futureDate).copy(services = listOf(storedService))
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(
            stored,
        ).copy(services = listOf(RequestedService(serviceId = storedService.id, count = 2)))

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(listOf(storedService, storedService), result.getOrNull()?.services)
        coVerify(exactly = 0) {
            fixture.businessClient.getAppointmentRescheduleContext(any(), any(), match { it.isNotEmpty() }, any())
        }
    }

    @Test
    fun `should resolve only newly added services from the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val storedService = stored.services.single()
        val added = Service.stub(businessId = stored.businessId, price = Money.parse("USD 25"))
        val update = keepingEverything(stored).copy(
            services = listOf(
                RequestedService(serviceId = storedService.id, count = 1),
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
            } returns
                Result.success(AppointmentRescheduleContext(employee = sameEmployee(stored), services = listOf(added)))
        }

        whenn()
        val result = fixture.sut(userId, update)

        then()
        val addedSnapshot =
            ServiceSnapshot(
                id = added.id,
                name = added.name,
                groupId = added.group.id,
                groupName = added.group.name,
                price = added.price,
                duration = added.duration,
            )
        assertEquals(listOf(storedService, addedSnapshot), result.getOrNull()?.services)
    }

    @Test
    fun `should resolve a newly assigned employee from the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val newEmployee = Employee.stub(businessId = stored.businessId, name = "Ann", lastName = "Lee")
        val update = keepingEverything(stored).copy(employeeId = newEmployee.id)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(
            EmployeeSnapshot(id = newEmployee.id, userId = newEmployee.userId, fullName = "Ann Lee"),
            result.getOrNull()?.employee,
        )
    }

    @Test
    fun `should not write when the business cannot resolve the change`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val update = keepingEverything(stored).copy(employeeId = Uuid.random())
        val employeeNotFound = Error.NotFound()
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery {
                businessClient.getAppointmentRescheduleContext(stored.businessId, update.employeeId, emptyList(), false)
            } returns Result.failure(employeeNotFound)
        }

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(employeeNotFound, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should take the settings lock only after resolving the change`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val update = keepingEverything(stored).copy(employeeId = Uuid.random())
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { businessClient.getAppointmentRescheduleContext(any(), any(), any(), any()) } returns
                Result.failure(Error.NotFound())
        }

        whenn()
        fixture.sut(userId, update)

        then()
        coVerify(exactly = 0) { fixture.settingsDataSource.getForUpdate(any()) }
        coVerify(exactly = 0) { fixture.appointmentDataSource.getForUpdate(any()) }
    }

    @Test
    fun `should reject an empty service selection`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(Uuid.random(), AppointmentUpdate.stub(services = emptyList()))

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointment.Error.InvalidServiceSelection)
        coVerify(exactly = 0) { fixture.appointmentDataSource.getForUpdate(any()) }
    }

    @Test
    fun `should reject a service selection with a non-positive count`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(
            Uuid.random(),
            AppointmentUpdate.stub(services = listOf(RequestedService.stub(count = 0))),
        )

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointment.Error.InvalidServiceSelection)
    }

    @Test
    fun `should reject a service selection listing the same service twice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val serviceId = Uuid.random()

        whenn()
        val result = fixture.sut(
            Uuid.random(),
            AppointmentUpdate.stub(
                services = listOf(
                    RequestedService.stub(serviceId = serviceId),
                    RequestedService.stub(serviceId = serviceId),
                ),
            ),
        )

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointment.Error.InvalidServiceSelection)
    }

    @Test
    fun `should return failure when appointment does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val update = AppointmentUpdate.stub(date = futureDate)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentDataSource.get(update.id) } throws Error.NotFound()
        }

        whenn()
        val result = fixture.sut(Uuid.random(), update)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should return failure when business settings do not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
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
    fun `should lock the settings, then the appointment, before reading the permission when booking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        fixture.sut(userId, keepingEverything(stored))

        then()
        coVerifyOrder {
            fixture.appointmentDataSource.get(stored.id)
            fixture.appointmentPermissionDataSource.getPermission(userId, stored.businessId)
            fixture.settingsDataSource.getForUpdate(stored.businessId)
            fixture.appointmentDataSource.getForUpdate(stored.id)
            fixture.appointmentPermissionDataSource.getPermission(userId, stored.businessId)
            fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any())
            fixture.appointmentDataSource.update(any<Appointment>())
        }
    }

    @Test
    fun `should return a conflict when the appointment changed while the change was resolved`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { appointmentDataSource.getForUpdate(stored.id) } returns stored.copy(note = "Changed meanwhile")
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is Error.TransactionConflict)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should check the permission again after taking the locks`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { appointmentPermissionDataSource.getPermission(userId, stored.businessId) } returnsMany listOf(
                ResourcePermission(view = false, update = true, delete = false),
                ResourcePermission.NONE,
            )
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should check permission against the stored appointment business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored, permission = ResourcePermission.NONE)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored).copy(employeeId = Uuid.random()))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.businessClient.getAppointmentRescheduleContext(any(), any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should return failure when user has view permission on another employee's appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(
            userId,
            stored,
            permission = ResourcePermission(view = true, update = false, delete = false),
        )

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
    }

    @Test
    fun `should update own appointment with view permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate).copy(employee = EmployeeSnapshot.stub(userId = userId))
        fixture.givenValidUpdate(
            userId,
            stored,
            permission = ResourcePermission(view = true, update = false, delete = false),
        )

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should return failure when caller is a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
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
    fun `should return failure when appointment is cancelled`() = runUnitTest {
        given()
        assertRejectsStoredStatus(AppointmentStatus.CANCELLED) { it is AppointmentStatusError.AlreadyCancelled }
    }

    @Test
    fun `should reschedule a completed appointment within its edit window`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 1.days).copy(status = AppointmentStatus.COMPLETED)
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored)

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(
            stored.copy(
                date = laterDate,
                note = "Updated note",
                status = AppointmentStatus.SCHEDULED,
                completedBy = null,
                priceAdjustment = null,
            ),
            result.getOrNull(),
        )
        coVerify(exactly = 1) { fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any()) }
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AppointmentEvent.ClientVisitBooked::class), any()) }
    }

    @Test
    fun `should reschedule a no-show appointment within its edit window`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 1.days).copy(status = AppointmentStatus.NO_SHOW)
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored)

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(
            stored.copy(
                date = laterDate,
                note = "Updated note",
                status = AppointmentStatus.SCHEDULED,
                completedBy = null,
                priceAdjustment = null,
            ),
            result.getOrNull(),
        )
        coVerify(exactly = 1) { fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any()) }
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AppointmentEvent.ClientVisitBooked::class), any()) }
    }

    @Test
    fun `should return failure when date is in the past`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored, date = Instant.fromEpochMilliseconds(0)))

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointment.Error.DateInThePastNotAllowed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should return failure when workday not allowed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        with(fixture) {
            givenValidUpdate(userId, stored)
            every { settings.requireBookable(any(), any(), any()) } throws BookingScheduleError.BusinessDateNotAllowed()
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.BusinessDateNotAllowed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should return failure when time not allowed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        with(fixture) {
            givenValidUpdate(userId, stored)
            every { settings.requireBookable(any(), any(), any()) } throws
                BookingScheduleError.BusinessTimeNotAllowed(emptyList())
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.BusinessTimeNotAllowed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    private suspend fun assertRejectsStoredStatus(status: AppointmentStatus, isExpected: (Throwable?) -> Boolean) {
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate).copy(status = status)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored).copy(employeeId = Uuid.random()))

        then()
        assertTrue(isExpected(result.exceptionOrNull()))
        coVerify(exactly = 0) { fixture.businessClient.getAppointmentRescheduleContext(any(), any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should return failure when the appointment ended more than a week ago`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 30.days)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is AppointmentStatusError.EditWindowClosed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should tell the business the client has a visit until the rescheduled appointment ends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val rescheduled = fixture.sut(userId, keepingEverything(stored)).getOrThrow()

        then()
        val visit = fixture.sentEvents.filterIsInstance<AppointmentEvent.ClientVisitBooked>().single()
        assertEquals(stored.businessId, visit.businessId)
        assertEquals(stored.client.id, visit.clientId)
        assertEquals(rescheduled.dateEnd, visit.visitEnd)
        assertTrue(fixture.sentInTransaction.all { it })
    }

    @Test
    fun `should reopen a system completed appointment when rescheduling within its edit window`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 1.days).copy(
            status = AppointmentStatus.COMPLETED,
            completedBy = AppointmentCompletedBy.SYSTEM,
            priceAdjustment = PriceAdjustment.stub(),
        )
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored)

        whenn()
        val result = fixture.sut(userId, update)

        then()
        val expected = stored.copy(
            date = laterDate,
            note = "Updated note",
            status = AppointmentStatus.SCHEDULED,
            completedBy = null,
            priceAdjustment = null,
        )
        assertEquals(expected, result.getOrNull())
        coVerifyOrder {
            fixture.appointmentDataSource.reopen(stored.id)
            fixture.appointmentDataSource.update(expected)
        }
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AppointmentEvent.ClientVisitBooked::class), any()) }
    }

    @Test
    fun `should reject rescheduling an unresolved appointment`() = runUnitTest {
        given()
        assertRejectsStoredStatus(AppointmentStatus.UNRESOLVED) { it is AppointmentStatusError.EditWindowClosed }
    }

    @Test
    fun `should preserve a completed outcome when editing its note`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 1.days).copy(
            status = AppointmentStatus.COMPLETED,
            completedBy = AppointmentCompletedBy.USER,
            priceAdjustment = PriceAdjustment.stub(),
        )
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored, date = stored.date)

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(stored.copy(note = "Updated note"), result.getOrNull())
        coVerify(exactly = 0) { fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentDataSource.reopen(any()) }
    }

    @Test
    fun `should preserve a no-show outcome when editing its note`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 1.days).copy(
            status = AppointmentStatus.NO_SHOW,
            completedBy = null,
            priceAdjustment = PriceAdjustment.stub(),
        )
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored, date = stored.date)

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(stored.copy(note = "Updated note"), result.getOrNull())
        coVerify(exactly = 0) { fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentDataSource.reopen(any()) }
    }

    @Test
    fun `should not recheck availability when correcting the services of a completed appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 1.days).copy(
            status = AppointmentStatus.COMPLETED,
            completedBy = AppointmentCompletedBy.USER,
        )
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored, date = stored.date).copy(
            services = stored.services.map { RequestedService(serviceId = it.id, count = 2) },
        )

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(AppointmentStatus.COMPLETED, result.getOrNull()?.status)
        assertEquals(stored.services.size * 2, result.getOrNull()?.services?.size)
        coVerify(exactly = 0) { fixture.businessClient.getAppointmentRescheduleContext(any(), any(), any(), any()) }
        verify(exactly = 0) { fixture.settings.requireBookable(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any()) }
    }

    @Test
    fun `should recheck availability when the services of a scheduled appointment change in place`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        coEvery {
            fixture.appointmentDataSource.getEmployeeBookings(stored.businessId, stored.employee.id, any())
        } returns listOf(BookedRange.stub(start = stored.dateEnd, end = stored.dateEnd + 30.minutes))
        val update = keepingEverything(stored, date = stored.date).copy(
            services = stored.services.map { RequestedService(serviceId = it.id, count = 2) },
        )

        whenn()
        val result = fixture.sut(userId, update)

        then()
        val busy = result.exceptionOrNull() as BookingConflictError.EmployeeBusy
        assertEquals(listOf(TimeSlot(stored.dateEnd, stored.dateEnd + 30.minutes)), busy.conflicts)
    }

    @Test
    fun `should check a rescheduled slot against the assigned employee's schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        every { fixture.settings.requireBookable(any(), any(), employeeSchedule) } throws
            BookingScheduleError.EmployeeTimeNotAllowed(emptyList())

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.EmployeeTimeNotAllowed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should move an appointment of a suspended employee it keeps, checking their schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        val suspended = sameEmployee(stored).copy(suspendedAt = Instant.parse("2000-01-01T00:00:00Z"))
        coEvery {
            fixture.businessClient.getAppointmentRescheduleContext(
                stored.businessId,
                stored.employee.id,
                emptyList(),
                true,
            )
        } returns Result.success(AppointmentRescheduleContext(employee = suspended, services = emptyList()))

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.isSuccess)
        verify(exactly = 1) { fixture.settings.requireBookable(laterDate, any(), employeeSchedule) }
    }

    @Test
    fun `should refuse moving the appointment to a time after the kept employee leaves`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        val leaving = sameEmployee(stored).copy(leavesAt = Instant.parse("2099-01-01T12:00:00Z"))
        coEvery {
            fixture.businessClient.getAppointmentRescheduleContext(
                stored.businessId,
                stored.employee.id,
                emptyList(),
                true,
            )
        } returns Result.success(AppointmentRescheduleContext(employee = leaving, services = emptyList()))

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointment.Error.EmployeeLeaving)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should refuse giving the appointment to an employee who leaves before it ends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val newEmployee = Employee.stub(businessId = stored.businessId, leavesAt = laterDate)
        val update = keepingEverything(stored).copy(employeeId = newEmployee.id)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertTrue(result.exceptionOrNull() is UpdateAppointment.Error.EmployeeLeaving)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should give the appointment to an employee who leaves after it ends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val newEmployee = Employee.stub(
            businessId = stored.businessId,
            leavesAt = Instant.parse("2099-02-01T00:00:00Z"),
        )
        val update = keepingEverything(stored).copy(employeeId = newEmployee.id)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertEquals(newEmployee.id, result.getOrNull()?.employee?.id)
    }

    @Test
    fun `should check only the business schedule when the kept employee was removed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        coEvery {
            fixture.businessClient.getAppointmentRescheduleContext(
                stored.businessId,
                stored.employee.id,
                emptyList(),
                true,
            )
        } returns Result.success(AppointmentRescheduleContext(employee = null, services = emptyList()))

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertEquals(stored.employee, result.getOrNull()?.employee)
        verify(exactly = 1) { fixture.settings.requireBookable(laterDate, any(), null) }
    }

    @Test
    fun `should check the slot against the schedule of a newly assigned employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val newEmployee = Employee.stub(businessId = stored.businessId, schedule = Schedule.empty())
        val update = keepingEverything(stored).copy(employeeId = newEmployee.id)
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery {
                businessClient.getAppointmentRescheduleContext(stored.businessId, newEmployee.id, emptyList(), false)
            } returns Result.success(AppointmentRescheduleContext(employee = newEmployee, services = emptyList()))
            every { settings.requireBookable(any(), any(), Schedule.empty()) } throws
                BookingScheduleError.EmployeeDateNotAllowed()
        }

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.EmployeeDateNotAllowed)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should check a scheduled appointment whose services change in place against the employee's schedule`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val stored = Appointment.stub(date = futureDate)
            fixture.givenValidUpdate(userId, stored)
            val update = keepingEverything(stored, date = stored.date).copy(
                services = stored.services.map { RequestedService(serviceId = it.id, count = 2) },
            )

            whenn()
            val result = fixture.sut(userId, update)

            then()
            assertTrue(result.isSuccess)
            verify(exactly = 1) { fixture.settings.requireBookable(any(), any(), employeeSchedule) }
        }

    @Test
    fun `should not ask for the employee's schedule when only the note of a scheduled appointment changes`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val stored = Appointment.stub(date = futureDate)
            fixture.givenValidUpdate(userId, stored)

            whenn()
            val result = fixture.sut(userId, keepingEverything(stored, date = stored.date))

            then()
            assertTrue(result.isSuccess)
            coVerify(exactly = 0) { fixture.businessClient.getAppointmentRescheduleContext(any(), any(), any(), any()) }
            verify(exactly = 0) { fixture.settings.requireBookable(any(), any(), any()) }
        }

    @Test
    fun `should edit the note of an appointment on a day that became a business day off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        with(fixture) {
            givenValidUpdate(userId, stored)
            every { settings.requireBookable(any(), any(), any()) } throws BookingScheduleError.BusinessDateNotAllowed()
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored, date = stored.date))

        then()
        assertEquals(stored.copy(note = "Updated note"), result.getOrNull())
    }

    @Test
    fun `should not reschedule onto another booking of the employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { appointmentDataSource.getEmployeeBookings(stored.businessId, stored.employee.id, any()) } returns
                listOf(BookedRange.stub(start = laterDate, end = laterDate + 30.minutes))
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is BookingConflictError.EmployeeBusy)
        coVerify(exactly = 0) { fixture.appointmentDataSource.update(any()) }
    }

    @Test
    fun `should not count the rescheduled appointment itself as the employee's other booking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { appointmentDataSource.getEmployeeBookings(stored.businessId, stored.employee.id, any()) } returns
                listOf(BookedRange.stub(id = stored.id, start = laterDate, end = laterDate + 30.minutes))
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should edit the note of an appointment that keeps its slot next to another booking of the employee`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val stored = Appointment.stub(date = futureDate)
            with(fixture) {
                givenValidUpdate(userId, stored)
                coEvery { appointmentDataSource.getEmployeeBookings(any(), any(), any()) } returns
                    listOf(BookedRange.stub(start = stored.dateEnd, end = stored.dateEnd + 30.minutes))
            }

            whenn()
            val result = fixture.sut(userId, keepingEverything(stored, date = stored.date))

            then()
            assertEquals(stored.copy(note = "Updated note"), result.getOrNull())
            coVerify(exactly = 0) { fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any()) }
        }

    @Test
    fun `should record the reopening of a rescheduled no-show in the client's appointment counts`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 1.days).copy(status = AppointmentStatus.NO_SHOW)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        fixture.sut(userId, keepingEverything(stored))

        then()
        val reopening = AppointmentStatusChange(
            stored.businessId,
            stored.client.id,
            from = AppointmentStatus.NO_SHOW,
            to = AppointmentStatus.SCHEDULED,
        )
        coVerifyOrder {
            fixture.appointmentDataSource.reopen(stored.id)
            fixture.appointmentDataSource.update(any<Appointment>())
            fixture.statsDataSource.record(reopening)
        }
    }

    @Test
    fun `should not record a change in the client's appointment counts when the time is kept`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        fixture.sut(userId, keepingEverything(stored, date = stored.date))

        then()
        coVerify(exactly = 0) { fixture.statsDataSource.record(any()) }
    }

    @Test
    fun `should tell the client and both employees when the appointment moves to another employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val clientUserId = Uuid.random()
        val stored = Appointment.stub(date = futureDate).copy(
            client = ClientSnapshot.stub(userId = clientUserId),
            services = listOf(ServiceSnapshot.stub(name = "Haircut")),
        )
        val newEmployee = Employee.stub(businessId = stored.businessId)
        val business = BusinessSnapshot.stub(id = stored.businessId, name = "Barbershop", timeZone = TimeZone.UTC)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee, business)
        }

        whenn()
        val moved = fixture.sut(userId, keepingEverything(stored).copy(employeeId = newEmployee.id)).getOrThrow()

        then()
        val expectedRecipients = listOf(
            ReassignmentRole.CLIENT to clientUserId,
            ReassignmentRole.EMPLOYEE to newEmployee.userId,
            ReassignmentRole.PREVIOUS_EMPLOYEE to stored.employee.userId,
        )
        assertEquals(expectedRecipients, fixture.reassignmentRecipients())
        fixture.sentEvents.filterIsInstance<AppointmentEvent.Reassigned>().forEach { reassigned ->
            assertEquals(stored.id, reassigned.appointmentId)
            assertEquals(stored.businessId, reassigned.businessId)
            assertEquals(moved.date, reassigned.from)
            assertEquals(moved.dateEnd, reassigned.to)
            assertEquals(TimeZone.UTC, reassigned.timeZone)
            assertEquals("Barbershop", reassigned.businessName)
            assertEquals(listOf("Haircut"), reassigned.serviceNames)
        }
        assertTrue(fixture.sentInTransaction.all { it })
    }

    @Test
    fun `should not tell a previous employee whose account was erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate).let { it.copy(employee = it.employee.copy(erased = true)) }
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        fixture.sut(userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        val expectedRecipients = listOf(
            ReassignmentRole.CLIENT to stored.client.userId,
            ReassignmentRole.EMPLOYEE to newEmployee.userId,
        )
        assertEquals(expectedRecipients, fixture.reassignmentRecipients())
    }

    @Test
    fun `should not tell the previous employee who gave their appointment away themselves`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = Appointment.stub(date = futureDate)
        val previousEmployeeUserId = stored.employee.userId
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(previousEmployeeUserId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        fixture.sut(previousEmployeeUserId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        val expectedRecipients = listOf(
            ReassignmentRole.CLIENT to stored.client.userId,
            ReassignmentRole.EMPLOYEE to newEmployee.userId,
        )
        assertEquals(expectedRecipients, fixture.reassignmentRecipients())
    }

    @Test
    fun `should not tell the new employee who moved the appointment to themselves`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = Appointment.stub(date = futureDate)
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(newEmployee.userId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        fixture.sut(newEmployee.userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        val expectedRecipients = listOf(
            ReassignmentRole.CLIENT to stored.client.userId,
            ReassignmentRole.PREVIOUS_EMPLOYEE to stored.employee.userId,
        )
        assertEquals(expectedRecipients, fixture.reassignmentRecipients())
    }

    @Test
    fun `should not tell a client who moved their own appointment to another employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = Appointment.stub(date = futureDate)
        val clientUserId = requireNotNull(stored.client.userId)
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(clientUserId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        fixture.sut(clientUserId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        val expectedRecipients = listOf(
            ReassignmentRole.EMPLOYEE to newEmployee.userId,
            ReassignmentRole.PREVIOUS_EMPLOYEE to stored.employee.userId,
        )
        assertEquals(expectedRecipients, fixture.reassignmentRecipients())
    }

    @Test
    fun `should send no reassignment when nobody else is left to tell`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = Appointment.stub(date = futureDate).let {
            it.copy(client = ClientSnapshot.stub(userId = null), employee = it.employee.copy(erased = true))
        }
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(newEmployee.userId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        val result = fixture.sut(newEmployee.userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.sentEvents.none { it is AppointmentEvent.Reassigned })
    }

    @Test
    fun `should send no reassignment when the appointment keeps its employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(fixture.sentEvents.none { it is AppointmentEvent.Reassigned })
    }

    @Test
    fun `should read the business for the notice only after taking the locks`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        fixture.sut(userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        coVerifyOrder {
            fixture.settingsDataSource.getForUpdate(stored.businessId)
            fixture.appointmentDataSource.getForUpdate(stored.id)
            fixture.subscriptionDataSource.getBusinessSnapshot(stored.businessId)
        }
    }

    @Test
    fun `should not move the appointment when its business is no longer known`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
            coEvery { subscriptionDataSource.getBusinessSnapshot(stored.businessId) } returns null
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        assertTrue(fixture.sentEvents.none { it is AppointmentEvent.Reassigned })
    }

    @Test
    fun `should tell the client the new time when their appointment is rescheduled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val clientUserId = Uuid.random()
        val stored = Appointment.stub(date = futureDate).copy(
            client = ClientSnapshot.stub(userId = clientUserId),
            services = listOf(ServiceSnapshot.stub(name = "Haircut")),
        )
        val business = BusinessSnapshot.stub(id = stored.businessId, name = "Barbershop", timeZone = TimeZone.UTC)
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { subscriptionDataSource.getBusinessSnapshot(stored.businessId) } returns business
        }

        whenn()
        val moved = fixture.sut(userId, keepingEverything(stored)).getOrThrow()

        then()
        val expected = AppointmentEvent.Changed(
            clientUserId = clientUserId,
            appointmentId = stored.id,
            businessId = stored.businessId,
            from = laterDate,
            to = moved.dateEnd,
            previousFrom = futureDate,
            servicesChanged = false,
            timeZone = TimeZone.UTC,
            businessName = "Barbershop",
            serviceNames = listOf("Haircut"),
        )
        assertEquals(
            listOf(expected),
            fixture.changeNotices().map {
                it.copy(idempotencyKey = expected.idempotencyKey, occurredAt = expected.occurredAt)
            },
        )
        assertTrue(fixture.sentInTransaction.all { it })
    }

    @Test
    fun `should tell the client when the services of their upcoming appointment change`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate).copy(
            services = listOf(ServiceSnapshot.stub(name = "Haircut")),
        )
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored, date = stored.date).copy(
            services = stored.services.map { RequestedService(serviceId = it.id, count = 2) },
        )

        whenn()
        fixture.sut(userId, update)

        then()
        val notice = fixture.changeNotices().single()
        assertEquals(stored.client.userId, notice.clientUserId)
        assertTrue(notice.servicesChanged)
        assertEquals(futureDate, notice.from)
        assertEquals(futureDate, notice.previousFrom)
        assertEquals(listOf("Haircut", "Haircut"), notice.serviceNames)
    }

    @Test
    fun `should tell the client once when the time and the services change together`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored).copy(
            services = stored.services.map { RequestedService(serviceId = it.id, count = 2) },
        )

        whenn()
        fixture.sut(userId, update)

        then()
        val notice = fixture.changeNotices().single()
        assertTrue(notice.servicesChanged)
        assertEquals(laterDate, notice.from)
        assertEquals(futureDate, notice.previousFrom)
    }

    @Test
    fun `should tell nobody when only the note changes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)

        whenn()
        fixture.sut(userId, keepingEverything(stored, date = stored.date))

        then()
        assertTrue(fixture.changeNotices().isEmpty())
        assertTrue(fixture.reassignmentRecipients().isEmpty())
        coVerify(exactly = 0) { fixture.subscriptionDataSource.getBusinessSnapshot(any()) }
    }

    @Test
    fun `should tell nobody when the services of a completed appointment are corrected`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 1.days).copy(
            status = AppointmentStatus.COMPLETED,
            completedBy = AppointmentCompletedBy.USER,
        )
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored, date = stored.date).copy(
            services = stored.services.map { RequestedService(serviceId = it.id, count = 2) },
        )

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.changeNotices().isEmpty())
    }

    @Test
    fun `should tell nobody when the services of an appointment that has started change`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = Clock.System.now() - 10.minutes)
        fixture.givenValidUpdate(userId, stored)
        val update = keepingEverything(stored, date = stored.date).copy(
            services = stored.services.map { RequestedService(serviceId = it.id, count = 2) },
        )

        whenn()
        val result = fixture.sut(userId, update)

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.changeNotices().isEmpty())
    }

    @Test
    fun `should not tell a client without an account about the new time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate).copy(client = ClientSnapshot.stub(userId = null))
        fixture.givenValidUpdate(userId, stored)

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.changeNotices().isEmpty())
    }

    @Test
    fun `should not tell a client who rescheduled their own appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = Appointment.stub(date = futureDate)
        val clientUserId = requireNotNull(stored.client.userId)
        fixture.givenValidUpdate(clientUserId, stored)

        whenn()
        val result = fixture.sut(clientUserId, keepingEverything(stored))

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.changeNotices().isEmpty())
    }

    @Test
    fun `should tell the client only of the new employee when the time changes too`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        val newEmployee = Employee.stub(businessId = stored.businessId)
        with(fixture) {
            givenValidUpdate(userId, stored)
            givenNewEmployee(stored, newEmployee, BusinessSnapshot.stub(id = stored.businessId))
        }

        whenn()
        fixture.sut(userId, keepingEverything(stored).copy(employeeId = newEmployee.id))

        then()
        assertTrue(fixture.changeNotices().isEmpty())
        assertTrue(ReassignmentRole.CLIENT to stored.client.userId in fixture.reassignmentRecipients())
    }

    @Test
    fun `should not reschedule the appointment when its business is no longer known`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        with(fixture) {
            givenValidUpdate(userId, stored)
            coEvery { subscriptionDataSource.getBusinessSnapshot(stored.businessId) } returns null
        }

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        assertTrue(fixture.changeNotices().isEmpty())
    }

    @Test
    fun `should let staff reschedule while online booking is paused`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        every { fixture.settings.onlineBookingPaused } returns true

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertEquals(stored.copy(date = laterDate, note = "Updated note"), result.getOrNull())
    }

    @Test
    fun `should let staff reschedule past the clients' booking limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        every { fixture.settings.maxBookingDaysAhead } returns 1
        every { fixture.settings.isWithinBookingWindow(any<Instant>(), any()) } returns false

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertEquals(stored.copy(date = laterDate, note = "Updated note"), result.getOrNull())
    }

    @Test
    fun `should let staff reschedule inside the clients' booking notice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val stored = Appointment.stub(date = futureDate)
        fixture.givenValidUpdate(userId, stored)
        every { fixture.settings.minBookingNoticeMinutes } returns 10_080
        every { fixture.settings.isWithinBookingNotice(any(), any()) } returns true

        whenn()
        val result = fixture.sut(userId, keepingEverything(stored))

        then()
        assertEquals(stored.copy(date = laterDate, note = "Updated note"), result.getOrNull())
    }
}
