package com.bookk.appointments.domain.impl.operation

import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.exceptions.JWTVerificationException
import com.auth0.jwt.interfaces.Claim
import com.auth0.jwt.interfaces.DecodedJWT
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BookingConflictError
import com.bookk.appointments.domain.api.entity.BookingQuoteError
import com.bookk.appointments.domain.api.entity.BookingReference
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.entity.ClientSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.InstantAppointmentDraft
import com.bookk.appointments.domain.api.entity.RequestedService
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.appointments.domain.api.entity.TimeSlot
import com.bookk.appointments.domain.api.operation.CreateInstantAppointment
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.appointments.domain.datasource.BookingReferenceDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.appointments.domain.datasource.DeletedClientDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.business.domain.api.appointment.entity.AppointmentBookingContext
import com.bookk.business.domain.api.appointment.operation.GetStaffBookingContext
import com.bookk.business.domain.api.client.entity.ClientRemote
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
import com.bookk.server.business.client.api.QuoteClaims
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import library.signing.TokenValidator
import library.signing.TokenValidatorFactory
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class CreateInstantAppointmentImplTest {

    private class SutFixture(val callerId: Uuid = Uuid.random()) {
        val requestDataSource = mockk<AppointmentRequestDataSource>()
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val appointmentDataSource = mockk<AppointmentDataSource>()
        val statsDataSource = mockk<ClientAppointmentStatsDataSource>(relaxUnitFun = true)
        val settingsDataSource = mockk<AppointmentSettingsDataSource>()
        val referenceDataSource = mockk<BookingReferenceDataSource>()
        val settings = mockk<AppointmentSettings> { every { bookingGap() } returns 0.minutes }
        val transactionManager = mockk<TransactionManager>()
        val tokenValidatorFactory = mockk<TokenValidatorFactory>()
        val businessClient = mockk<BusinessClient>()
        val deletedUserDataSource = mockk<DeletedUserDataSource>()
        val deletedClientDataSource = mockk<DeletedClientDataSource>()
        val eventProducer = mockk<StandardEventProducer>()
        val sentEvents = mutableListOf<AppointmentEvent>()
        val sentInTransaction = mutableListOf<Boolean>()
        val businessId = Uuid.random()
        val service = Service.stub(businessId = businessId, price = Money.parse("UAH 250.00"), duration = 45.minutes)
        val clientUserId = Uuid.random()
        val context = AppointmentBookingContext.stub(
            employee = Employee.stub(businessId = businessId, userId = callerId),
            client = ClientRemote.stub(userId = clientUserId),
            services = listOf(service),
            clientDetailsUpdatedAt = Instant.fromEpochSeconds(7),
        )
        val draft = InstantAppointmentDraft.stub(
            businessId = businessId,
            employeeId = context.employee.id,
            clientId = context.client.id,
            services = listOf(RequestedService.stub(serviceId = service.id, count = 2)),
            date = Instant.parse("2099-01-01T10:00:00Z"),
        )
        val stored = mutableListOf<Appointment>()
        val storedInTransaction = mutableListOf<Boolean>()
        val permissionReadInTransaction = mutableListOf<Boolean>()

        val sut = CreateInstantAppointmentImpl(
            requestDataSource,
            appointmentPermissionDataSource,
            appointmentDataSource,
            statsDataSource,
            settingsDataSource,
            referenceDataSource,
            transactionManager,
            tokenValidatorFactory,
            businessClient,
            deletedUserDataSource,
            deletedClientDataSource,
            eventProducer,
        )

        init {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.reserveOfferToken(draft.offerToken) } returns true
            coEvery { requestDataSource.releaseOfferToken(draft.offerToken) } returns Unit
            coEvery {
                businessClient.getStaffBookingContext(businessId, draft.employeeId, draft.clientId, listOf(service.id))
            } returns Result.success(context)
            grant(ResourcePermission(view = true, update = false, delete = false))
            coEvery { deletedUserDataSource.isDeletedForShare(any()) } returns false
            coEvery { deletedClientDataSource.isDeletedForShare(any(), any()) } returns false
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { referenceDataSource.getTaken(businessId, any()) } returns emptySet()
            coEvery { appointmentDataSource.getEmployeeBookings(any(), any(), any()) } returns emptyList()
            coEvery { appointmentDataSource.create(any<Appointment>()) } coAnswers {
                stored += firstArg<Appointment>()
                storedInTransaction += transactionManager.isInTransaction()
                firstArg()
            }
            acceptQuote(total = "UAH 500.00", duration = 90.minutes.toString())
            coEvery { eventProducer.send(any<AppointmentEvent>(), any()) } coAnswers {
                sentEvents += firstArg<AppointmentEvent>()
                sentInTransaction += transactionManager.isInTransaction()
            }
        }

        fun grant(permission: ResourcePermission) {
            coEvery { appointmentPermissionDataSource.getPermission(callerId, businessId) } coAnswers {
                permissionReadInTransaction += transactionManager.isInTransaction()
                permission
            }
        }

        fun bookAnotherEmployee() {
            val anotherEmployee = context.employee.copy(userId = Uuid.random())
            coEvery { businessClient.getStaffBookingContext(any(), any(), any(), any()) } returns
                Result.success(context.copy(employee = anotherEmployee))
        }

        fun employeeLeavingAt(leavesAt: Instant) {
            val leaving = context.employee.copy(leavesAt = leavesAt)
            coEvery { businessClient.getStaffBookingContext(any(), any(), any(), any()) } returns
                Result.success(context.copy(employee = leaving))
        }

        fun acceptQuote(total: String, duration: String, businessIdClaim: String = businessId.toString()) {
            val validator = mockk<TokenValidator>()
            val verifier = mockk<JWTVerifier>()
            val decoded = mockk<DecodedJWT>()
            every { tokenValidatorFactory.forType(any()) } returns validator
            every { validator.verifier } returns verifier
            every { verifier.verify(draft.offerToken) } returns decoded
            every { decoded.getClaim(QuoteClaims.CLAIM_BUSINESS_ID) } returns claim(businessIdClaim)
            every { decoded.getClaim(QuoteClaims.CLAIM_TOTAL) } returns claim(total)
            every { decoded.getClaim(QuoteClaims.CLAIM_DURATION) } returns claim(duration)
            every { decoded.getClaim(QuoteClaims.CLAIM_SERVICES) } returns mockk {
                every { asList(String::class.java) } returns
                    QuoteClaims.encodeServiceCounts(listOf(service.id, service.id))
            }
        }

        fun rejectQuote() {
            val validator = mockk<TokenValidator>()
            every { tokenValidatorFactory.forType(any()) } returns validator
            every { validator.verifier } returns mockk {
                every { verify(draft.offerToken) } throws JWTVerificationException("invalid")
            }
        }

        private fun claim(value: String): Claim = mockk { every { asString() } returns value }
    }

    @Test
    fun `should book the business's client into the caller's own schedule from the resolved context`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        val appointment = result.getOrThrow()
        assertEquals(listOf(appointment), fixture.stored)
        assertEquals(fixture.callerId, appointment.initiatorUserId)
        assertEquals(fixture.businessId, appointment.businessId)
        assertEquals(
            EmployeeSnapshot(fixture.context.employee.id, fixture.callerId, "stub-name stub-lastname"),
            appointment.employee,
        )
        assertEquals(
            ClientSnapshot(
                fixture.context.client.id,
                "stub-name stub-lastname",
                "+10000000000",
                "stub@client.com",
                fixture.clientUserId,
                detailsUpdatedAt = Instant.fromEpochSeconds(7),
            ),
            appointment.client,
        )
        val serviceSnapshot =
            ServiceSnapshot(
                fixture.service.id,
                fixture.service.name,
                fixture.service.group.id,
                fixture.service.group.name,
                fixture.service.price,
                fixture.service.duration,
            )
        assertEquals(listOf(serviceSnapshot, serviceSnapshot), appointment.services)
        assertEquals(AppointmentStatus.SCHEDULED, appointment.status)
        assertEquals(fixture.draft.date, appointment.date)
        assertEquals(fixture.draft.note, appointment.note)
        assertEquals(listOf(true), fixture.storedInTransaction)
    }

    @Test
    fun `should let a caller with the update grant book another employee's schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.bookAnotherEmployee()
        fixture.grant(ResourcePermission(view = true, update = true, delete = false))

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.isSuccess)
        assertEquals(fixture.callerId, fixture.stored.single().initiatorUserId)
    }

    @Test
    fun `should refuse a caller with only the view grant booking another employee's schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.bookAnotherEmployee()

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        assertTrue(fixture.stored.isEmpty())
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken(fixture.draft.offerToken) }
    }

    @Test
    fun `should refuse a caller with no grant in the business, even for their own schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.grant(ResourcePermission.NONE)

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should refuse a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.appointmentPermissionDataSource.getPermission(fixture.callerId, fixture.businessId) } throws
            EmployeeAccessSuspended()

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
        assertTrue(fixture.stored.isEmpty())
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken(fixture.draft.offerToken) }
    }

    @Test
    fun `should check the permission in a transaction before taking the booking locks`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertEquals(listOf(true), fixture.permissionReadInTransaction)
        coVerifyOrder {
            fixture.appointmentPermissionDataSource.getPermission(fixture.callerId, fixture.businessId)
            fixture.deletedUserDataSource.isDeletedForShare(fixture.clientUserId)
        }
    }

    @Test
    fun `should refuse a quote token that was already used`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.requestDataSource.reserveOfferToken(fixture.draft.offerToken) } returns false

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingQuoteError.TokenAlreadyUsed)
        coVerify(exactly = 0) { fixture.businessClient.getStaffBookingContext(any(), any(), any(), any()) }
        coVerify(exactly = 0) { fixture.requestDataSource.releaseOfferToken(any()) }
    }

    @Test
    fun `should refuse an invalid quote token before asking business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.rejectQuote()

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingQuoteError.ServicesSignatureMiss)
        coVerify(exactly = 0) { fixture.businessClient.getStaffBookingContext(any(), any(), any(), any()) }
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken(fixture.draft.offerToken) }
    }

    @Test
    fun `should refuse a service with a non-positive count before using the offer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val draft = fixture.draft.copy(
            services = listOf(RequestedService.stub(serviceId = fixture.service.id, count = 0)),
        )

        whenn()
        val result = fixture.sut(fixture.callerId, draft)

        then()
        assertTrue(result.exceptionOrNull() is CreateInstantAppointment.Error.InvalidServiceSelection)
        coVerify(exactly = 0) { fixture.requestDataSource.reserveOfferToken(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse the same service listed twice before using the offer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val twice = List(2) { RequestedService.stub(serviceId = fixture.service.id, count = 1) }
        val draft = fixture.draft.copy(services = twice)

        whenn()
        val result = fixture.sut(fixture.callerId, draft)

        then()
        assertTrue(result.exceptionOrNull() is CreateInstantAppointment.Error.InvalidServiceSelection)
        coVerify(exactly = 0) { fixture.requestDataSource.reserveOfferToken(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a booking without services before using the offer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val draft = fixture.draft.copy(services = emptyList())

        whenn()
        val result = fixture.sut(fixture.callerId, draft)

        then()
        assertTrue(result.exceptionOrNull() is CreateInstantAppointment.Error.InvalidServiceSelection)
        coVerify(exactly = 0) { fixture.requestDataSource.reserveOfferToken(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a quote token issued for another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptQuote(
            total = "UAH 500.00",
            duration = 90.minutes.toString(),
            businessIdClaim = Uuid.random().toString(),
        )

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingQuoteError.ServicesSignatureMiss)
    }

    @Test
    fun `should report a price that changed since the quote`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptQuote(total = "UAH 400.00", duration = 90.minutes.toString())

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingQuoteError.PriceChanged)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should report a duration that changed since the quote`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptQuote(total = "UAH 500.00", duration = 60.minutes.toString())

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingQuoteError.DurationChanged)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should pass on a client business does not know and give the token back`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery {
            fixture.businessClient.getStaffBookingContext(any(), any(), any(), any())
        } returns Result.failure(GetStaffBookingContext.Error.ClientNotFound())

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is GetStaffBookingContext.Error.ClientNotFound)
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken(fixture.draft.offerToken) }
    }

    @Test
    fun `should reject a booking for a client whose account was deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.deletedUserDataSource.isDeletedForShare(fixture.clientUserId) } returns true

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should reject a booking for a client the business deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery {
            fixture.deletedClientDataSource.isDeletedForShare(fixture.businessId, fixture.context.client.id)
        } returns
            true

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should not look up an account for a client without one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery {
            fixture.businessClient.getStaffBookingContext(any(), any(), any(), any())
        } returns
            Result.success(
                fixture.context.copy(client = ClientRemote.stub(id = fixture.context.client.id, userId = null)),
            )

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.isSuccess)
        assertEquals(null, fixture.stored.single().client.userId)
        coVerify(exactly = 0) { fixture.deletedUserDataSource.isDeletedForShare(any()) }
    }

    @Test
    fun `should check both tombstones before locking the business settings`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.callerId, fixture.draft)

        then()
        coVerifyOrder {
            fixture.deletedUserDataSource.isDeletedForShare(fixture.clientUserId)
            fixture.deletedClientDataSource.isDeletedForShare(fixture.businessId, fixture.context.client.id)
            fixture.settingsDataSource.getForUpdate(fixture.businessId)
            fixture.appointmentDataSource.getEmployeeBookings(any(), any(), any())
            fixture.appointmentDataSource.create(any<Appointment>())
        }
    }

    @Test
    fun `should give the token back when the slot can't be booked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery {
            fixture.appointmentDataSource.getEmployeeBookings(fixture.businessId, fixture.context.employee.id, any())
        } returns listOf(BookedRange.stub(start = fixture.draft.date, end = fixture.draft.date + 30.minutes))

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingConflictError.EmployeeBusy)
        assertTrue(fixture.stored.isEmpty())
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken(fixture.draft.offerToken) }
    }

    @Test
    fun `should keep the token spent after booking`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.callerId, fixture.draft)

        then()
        coVerify(exactly = 1) { fixture.requestDataSource.reserveOfferToken(fixture.draft.offerToken) }
        coVerify(exactly = 0) { fixture.requestDataSource.releaseOfferToken(any()) }
    }

    @Test
    fun `should refuse a date in the past`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val draft = fixture.draft.copy(date = Instant.parse("2000-01-01T10:00:00Z"))

        whenn()
        val result = fixture.sut(fixture.callerId, draft)

        then()
        assertTrue(result.exceptionOrNull() is CreateInstantAppointment.Error.DateInThePastNotAllowed)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should refuse a slot ending after the employee leaves`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.employeeLeavingAt(Instant.parse("2099-01-01T11:00:00Z"))

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is CreateInstantAppointment.Error.EmployeeLeaving)
        assertTrue(fixture.stored.isEmpty())
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken(fixture.draft.offerToken) }
    }

    @Test
    fun `should book a slot ending when the employee leaves`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.employeeLeavingAt(Instant.parse("2099-01-01T11:30:00Z"))

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.isSuccess)
        assertEquals(1, fixture.stored.size)
    }

    @Test
    fun `should refuse a day the business doesn't work`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.settings.requireBookable(fixture.draft.date, any(), any()) } throws
            BookingScheduleError.BusinessDateNotAllowed()

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.BusinessDateNotAllowed)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should refuse a slot outside working hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.settings.requireBookable(fixture.draft.date, any(), any()) } throws
            BookingScheduleError.BusinessTimeNotAllowed(emptyList())

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.BusinessTimeNotAllowed)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should refuse a day the booked employee doesn't work`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeSchedule = fixture.context.employee.schedule
        every { fixture.settings.requireBookable(fixture.draft.date, any(), employeeSchedule) } throws
            BookingScheduleError.EmployeeDateNotAllowed()

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.EmployeeDateNotAllowed)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should refuse a slot outside the booked employee's working hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employeeSchedule = fixture.context.employee.schedule
        every { fixture.settings.requireBookable(fixture.draft.date, any(), employeeSchedule) } throws
            BookingScheduleError.EmployeeTimeNotAllowed(emptyList())

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.EmployeeTimeNotAllowed)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should return not found when the business has no appointment settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.settingsDataSource.getForUpdate(fixture.businessId) } returns null

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should tell the business the client has a visit until the appointment ends`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val appointment = fixture.sut(fixture.callerId, fixture.draft).getOrThrow()

        then()
        val visit = fixture.sentEvents.filterIsInstance<AppointmentEvent.ClientVisitBooked>().single()
        assertEquals(fixture.businessId, visit.businessId)
        assertEquals(fixture.context.client.id, visit.clientId)
        assertEquals(appointment.dateEnd, visit.visitEnd)
        assertEquals(listOf(true), fixture.sentInTransaction)
    }

    @Test
    fun `should number the appointment with a reference no other booking of the business has`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val offered = mutableListOf<Int>()
        coEvery { fixture.referenceDataSource.getTaken(fixture.businessId, any()) } answers {
            val candidates = secondArg<Collection<Int>>()
            offered += candidates
            setOf(candidates.first())
        }

        whenn()
        val appointment = fixture.sut(fixture.callerId, fixture.draft).getOrThrow()

        then()
        val reference = fixture.stored.single().reference
        assertTrue(BookingReference.isValid(reference))
        assertTrue(reference in offered && reference != offered.first())
        assertEquals(reference, appointment.reference)
    }

    @Test
    fun `should draw the reference after locking the business settings`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut(fixture.callerId, fixture.draft).getOrThrow()

        then()
        coVerifyOrder {
            fixture.settingsDataSource.getForUpdate(fixture.businessId)
            fixture.referenceDataSource.getTaken(fixture.businessId, any())
            fixture.appointmentDataSource.create(any<Appointment>())
        }
    }

    @Test
    fun `should not book when the employee has another booking at that time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery {
            fixture.appointmentDataSource.getEmployeeBookings(fixture.businessId, fixture.context.employee.id, any())
        } returns listOf(BookedRange.stub(start = fixture.draft.date, end = fixture.draft.date + 30.minutes))

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        val busy = result.exceptionOrNull() as BookingConflictError.EmployeeBusy
        assertEquals(listOf(TimeSlot(fixture.draft.date, fixture.draft.date + 30.minutes)), busy.conflicts)
        assertTrue(fixture.stored.isEmpty())
    }

    @Test
    fun `should count the booked appointment in the client's appointment counts`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        val appointment = result.getOrThrow()
        coVerifyOrder {
            fixture.appointmentDataSource.create(appointment)
            fixture.statsDataSource.record(AppointmentStatusChange.created(appointment))
        }
    }

    @Test
    fun `should let staff book instantly while online booking is paused`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.settings.onlineBookingPaused } returns true

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertEquals(listOf(result.getOrThrow()), fixture.stored)
    }

    @Test
    fun `should let staff book instantly past the clients' booking limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.settings.maxBookingDaysAhead } returns 1
        every { fixture.settings.isWithinBookingWindow(any<Instant>(), any()) } returns false

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertEquals(listOf(result.getOrThrow()), fixture.stored)
    }

    @Test
    fun `should let staff book instantly inside the clients' booking notice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.settings.minBookingNoticeMinutes } returns 10_080
        every { fixture.settings.isWithinBookingNotice(any(), any()) } returns true

        whenn()
        val result = fixture.sut(fixture.callerId, fixture.draft)

        then()
        assertEquals(listOf(result.getOrThrow()), fixture.stored)
    }
}
