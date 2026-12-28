package com.bookk.appointments.domain.impl.operation

import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.interfaces.Claim
import com.auth0.jwt.interfaces.DecodedJWT
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestDraft
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BookingConflictError
import com.bookk.appointments.domain.api.entity.BookingQuoteError
import com.bookk.appointments.domain.api.entity.BookingReference
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.RequestedService
import com.bookk.appointments.domain.api.operation.CreateAppointment
import com.bookk.appointments.domain.api.operation.CreateAppointmentRequest
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.BookingReferenceDataSource
import com.bookk.appointments.domain.datasource.DeletedClientDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.business.domain.api.appointment.entity.AppointmentBookingContext
import com.bookk.business.domain.api.appointment.operation.GetAppointmentBookingContext
import com.bookk.business.domain.api.client.entity.ClientRemote
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.service.entity.Service
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.TestClock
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
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.TimeZone
import library.schedule.Schedule
import library.schedule.WorkHour
import library.signing.TokenValidator
import library.signing.TokenValidatorFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

private fun flattenedIds(draft: AppointmentRequestDraft): List<Uuid> {
    return draft.services.flatMap { requested -> List(requested.count) { requested.serviceId } }
}

private fun distinctIds(draft: AppointmentRequestDraft): List<Uuid> = draft.services.map { it.serviceId }

private fun expand(context: AppointmentBookingContext, draft: AppointmentRequestDraft): List<Service> {
    val servicesById = context.services.associateBy { it.id }
    return draft.services.flatMap { requested -> List(requested.count) { servicesById.getValue(requested.serviceId) } }
}

internal class CreateAppointmentRequestImplTest {

    private val futureDate = Instant.parse("2099-01-01T00:00:00Z")

    private class SutFixture {
        val requestDataSource = mockk<AppointmentRequestDataSource> {
            coEvery { countPendingByUser(any(), any()) } returns 0
        }
        val appointmentDataSource = mockk<AppointmentDataSource> {
            coEvery { getEmployeeBookings(any(), any(), any()) } returns emptyList()
        }
        val settingsDataSource = mockk<AppointmentSettingsDataSource>()
        val referenceDataSource = mockk<BookingReferenceDataSource> {
            coEvery { getTaken(any(), any()) } returns emptySet()
        }
        val createAppointment = mockk<CreateAppointment>()
        val transactionManager = mockk<TransactionManager>()
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val eventProducer = mockk<StandardEventProducer>()
        val tokenValidatorFactory = mockk<TokenValidatorFactory>()
        val businessClient = mockk<BusinessClient>()
        val deletedUserDataSource = mockk<DeletedUserDataSource> { coEvery { isDeletedForShare(any()) } returns false }
        val deletedClientDataSource =
            mockk<DeletedClientDataSource> {
                coEvery { isDeletedForShare(any(), any()) } returns
                    false
            }
        val clock = TestClock(Instant.parse("2098-12-01T00:00:00Z"))

        val sut = CreateAppointmentRequestImpl(
            requestDataSource,
            appointmentDataSource,
            settingsDataSource,
            referenceDataSource,
            subscriptionDataSource,
            eventProducer,
            createAppointment,
            transactionManager,
            tokenValidatorFactory,
            businessClient,
            deletedUserDataSource,
            deletedClientDataSource,
            clock,
        )

        fun mockValidToken(draft: AppointmentRequestDraft, totalAmount: String, totalDuration: String) {
            val jwtVerifier = mockk<JWTVerifier>()
            val decodedJwt = mockk<DecodedJWT>()
            val servicesClaim = mockk<Claim>()
            val totalClaim = mockk<Claim>()
            val durationClaim = mockk<Claim>()
            val businessIdClaim = mockk<Claim>()
            val validator = mockk<TokenValidator>()

            coEvery { requestDataSource.reserveOfferToken("token") } returns true
            coEvery { requestDataSource.releaseOfferToken("token") } returns Unit
            every { validator.verifier } returns jwtVerifier
            every { tokenValidatorFactory.forType(any()) } returns validator
            every { jwtVerifier.verify("token") } returns decodedJwt
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_SERVICES) } returns servicesClaim
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_TOTAL) } returns totalClaim
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_DURATION) } returns durationClaim
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_BUSINESS_ID) } returns businessIdClaim
            every { servicesClaim.asList(String::class.java) } returns
                QuoteClaims.encodeServiceCounts(flattenedIds(draft))
            every { totalClaim.asString() } returns totalAmount
            every { durationClaim.asString() } returns totalDuration
            every { businessIdClaim.asString() } returns draft.businessId.toString()
        }
    }

    private fun openSettings(paused: Boolean = false): AppointmentSettings {
        return mockk {
            every { bookingGap() } returns 0.minutes
            every { onlineBookingPaused } returns paused
            every { isWithinBookingWindow(any<Instant>(), any()) } returns true
            every { isWithinBookingNotice(any(), any()) } returns false
        }
    }

    private fun bookingContext(
        businessId: Uuid,
        employeeId: Uuid,
        clientId: Uuid,
        serviceId: Uuid,
    ): AppointmentBookingContext {
        val employee = Employee.stub(id = employeeId, businessId = businessId)
        val client = ClientRemote.stub(id = clientId)
        val service = Service.stub(id = serviceId, businessId = businessId)
        return AppointmentBookingContext.stub(employee = employee, client = client, services = listOf(service))
    }

    private fun bookingContext(
        businessId: Uuid,
        employeeId: Uuid,
        clientId: Uuid,
        services: List<Service>,
    ): AppointmentBookingContext {
        val employee = Employee.stub(id = employeeId, businessId = businessId)
        val client = ClientRemote.stub(id = clientId)
        return AppointmentBookingContext.stub(employee = employee, client = client, services = services)
    }

    private fun draftFor(
        context: AppointmentBookingContext,
        businessId: Uuid,
        date: Instant,
        counts: Map<Uuid, Int> = context.services.associate { it.id to 1 },
    ) = AppointmentRequestDraft(
        businessId = businessId,
        employeeId = context.employee.id,
        services = context.services.map { RequestedService(it.id, counts.getValue(it.id)) },
        date = date,
        note = "Note",
        offerToken = "token",
    )

    private fun totalOf(
        services: List<Service>,
    ) = services.map { it.price }.reduce { acc, price -> acc + price }.toString()

    private fun durationOf(
        services: List<Service>,
    ) = services.fold(Duration.ZERO) { acc, service -> acc + service.duration }.toString()

    @Test
    fun `should create request successfully when valid request provided`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            .copy(clientDetailsUpdatedAt = Instant.fromEpochSeconds(7))
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val businessSnapshot = BusinessSnapshot.stub()
        val createdSlot = slot<AppointmentRequest>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(capture(createdSlot)) } answers { createdSlot.captured }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns businessSnapshot
            coEvery { eventProducer.send(any(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.requestDataSource.create(any()) }
        val created = createdSlot.captured
        assertEquals(userId, created.initiatorUserId)
        assertEquals(businessId, created.businessId)
        assertEquals(context.employee.id, created.employee.id)
        assertEquals(context.employee.userId, created.employee.userId)
        assertEquals("${context.employee.name} ${context.employee.lastName}", created.employee.fullName)
        assertEquals(context.client.id, created.client.id)
        assertEquals("${context.client.name} ${context.client.lastName}", created.client.fullName)
        assertEquals(context.client.phone, created.client.phone)
        assertEquals(context.client.email, created.client.email)
        assertEquals(Instant.fromEpochSeconds(7), created.client.detailsUpdatedAt)
        assertEquals(context.services.map { it.id }, created.services.map { it.id })
        assertEquals(draft.date, created.date)
        assertEquals(draft.note, created.note)
    }

    @Test
    fun `should refuse a demo account before opening a transaction or using the offer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), draft, isDemo = true)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.DemoRestricted) { result.toString() }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
        coVerify(exactly = 0) { fixture.requestDataSource.reserveOfferToken(any()) }
        coVerify(exactly = 0) { fixture.businessClient.getAppointmentBookingContext(any(), any(), any(), any()) }
    }

    @Test
    fun `should create request successfully with multiple counts of the same service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val serviceX = Service.stub(businessId = businessId)
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), listOf(serviceX))
        val draft = draftFor(context, businessId, futureDate, counts = mapOf(serviceX.id to 5))
        val settings = openSettings()
        val businessSnapshot = BusinessSnapshot.stub()
        val createdSlot = slot<AppointmentRequest>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(capture(createdSlot)) } answers { createdSlot.captured }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns businessSnapshot
            coEvery { eventProducer.send(any(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        val created = createdSlot.captured
        assertEquals(5, created.services.count { it.id == serviceX.id })
        assertEquals(serviceX.price.multipliedBy(5), created.totalAmount)
    }

    @Test
    fun `should reject a requested service with a non-positive count before using the offer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val draft = AppointmentRequestDraft.stub(
            services = listOf(RequestedService(Uuid.random(), 0)),
            date = futureDate,
        )

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.InvalidServiceSelection)
        coVerify(exactly = 0) { fixture.requestDataSource.reserveOfferToken(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should reject the same service requested twice before using the offer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val serviceId = Uuid.random()
        val draft = AppointmentRequestDraft.stub(
            services = listOf(RequestedService(serviceId, 2), RequestedService(serviceId, 3)),
            date = futureDate,
        )

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.InvalidServiceSelection)
        coVerify(exactly = 0) { fixture.requestDataSource.reserveOfferToken(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should reject a request without services before using the offer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val draft = AppointmentRequestDraft.stub(services = emptyList(), date = futureDate)

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.InvalidServiceSelection)
        coVerify(exactly = 0) { fixture.requestDataSource.reserveOfferToken(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should tell the client the business does not take appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns null
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.AppointmentsNotEnabled)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
    }

    @Test
    fun `should approve automatically with the booking time as the request's creation time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val approved = slot<AppointmentRequest>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns true
            coEvery { createAppointment.createBypassingPermissions(capture(approved), any()) } returns
                Result.success(mockk())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertEquals(fixture.clock.now, approved.captured.createdAt)
        assertNull(approved.captured.resolvedAt)
    }

    @Test
    fun `should number the request with a reference no other booking of the business has`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val created = slot<AppointmentRequest>()
        val offered = mutableListOf<Int>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { referenceDataSource.getTaken(businessId, any()) } answers {
                val candidates = secondArg<Collection<Int>>()
                offered += candidates
                setOf(candidates.first())
            }
            coEvery { requestDataSource.create(capture(created)) } answers { created.captured }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(any(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        fixture.sut.invoke(userId, draft, isDemo = false).getOrThrow()

        then()
        val reference = created.captured.reference
        assertTrue(BookingReference.isValid(reference))
        assertTrue(reference in offered && reference != offered.first())
        coVerifyOrder {
            fixture.settingsDataSource.getForUpdate(businessId)
            fixture.referenceDataSource.getTaken(businessId, any())
            fixture.requestDataSource.create(any())
        }
    }

    @Test
    fun `should pass the drawn reference on to the appointment when the business approves automatically`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val businessId = Uuid.random()
            val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            val draft = draftFor(context, businessId, futureDate)
            val settings = openSettings()
            val approved = slot<AppointmentRequest>()

            with(fixture) {
                coEvery {
                    businessClient.getAppointmentBookingContext(
                        businessId,
                        draft.employeeId,
                        userId,
                        distinctIds(draft),
                    )
                } returns Result.success(context)
                coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
                coEvery { settings.automaticApproval } returns true
                coEvery { createAppointment.createBypassingPermissions(capture(approved), any()) } returns
                    Result.success(mockk())
                mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
                transactionManager.mockTransaction()
            }

            whenn()
            fixture.sut.invoke(userId, draft, isDemo = false).getOrThrow()

            then()
            assertTrue(BookingReference.isValid(approved.captured.reference))
            coVerifyOrder {
                fixture.settingsDataSource.getForUpdate(businessId)
                fixture.referenceDataSource.getTaken(businessId, any())
                fixture.createAppointment.createBypassingPermissions(any(), any())
            }
        }

    @Test
    fun `should create request successfully when valid request provided with automatic approval`() = runUnitTest {
        given()

        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns true
            coEvery { createAppointment.createBypassingPermissions(any(), any()) } returns Result.success(mockk())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
        coVerify(exactly = 1) { fixture.createAppointment.createBypassingPermissions(any(), any()) }
    }

    @Test
    fun `should return failure when date is not in workday`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(draft.date, any(), any()) } throws
                BookingScheduleError.BusinessDateNotAllowed()
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is BookingScheduleError.BusinessDateNotAllowed)
    }

    @Test
    fun `should return failure when request date is in the past`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val pastDate = Instant.parse("2000-01-01T00:00:00Z")
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, pastDate)
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.DateInThePastNotAllowed)
    }

    @Test
    fun `should return failure when create request fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns true
            coEvery { createAppointment.createBypassingPermissions(any(), any()) } returns
                Result.failure(RuntimeException())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }
        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is RuntimeException)
    }

    @Test
    fun `should return failure when time is not in worktime`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } throws
                BookingScheduleError.BusinessTimeNotAllowed(emptyList())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is BookingScheduleError.BusinessTimeNotAllowed)
    }

    @Test
    fun `should return failure when create event fails to be sent`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val businessSnapshot = BusinessSnapshot.stub()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(any()) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(businessId) } returns businessSnapshot
            coEvery { eventProducer.send(any(), any()) } answers { throw RuntimeException("Producer fail") }
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }
        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is RuntimeException)
        assertEquals("Producer fail", result.exceptionOrNull()?.message)
    }

    @Test
    fun `should reject a request when the client already has the business's maximum of pending requests`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val businessId = Uuid.random()
            val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            val draft = draftFor(context, businessId, futureDate)
            val settings = openSettings()

            with(fixture) {
                coEvery {
                    businessClient.getAppointmentBookingContext(
                        businessId,
                        draft.employeeId,
                        userId,
                        distinctIds(draft),
                    )
                } returns Result.success(context)
                coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
                every { settings.automaticApproval } returns false
                every { settings.maxPendingRequestsPerClient } returns 3
                every { settings.requireBookable(any(), any(), any()) } just Runs
                coEvery { requestDataSource.countPendingByUser(userId, businessId) } returns 3
                mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
                transactionManager.mockTransaction()
            }

            whenn()
            val result = fixture.sut.invoke(userId, draft, isDemo = false)

            then()
            assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.PendingRequestsLimitReached)
            coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
        }

    @Test
    fun `should report a past date rather than the pending request limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2000-01-01T00:00:00Z"))
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            every { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 3
            coEvery { requestDataSource.countPendingByUser(userId, businessId) } returns 3
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.DateInThePastNotAllowed)
    }

    @Test
    fun `should accept a request while the client has fewer pending requests than the business allows`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val businessId = Uuid.random()
            val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            val draft = draftFor(context, businessId, futureDate)
            val settings = openSettings()

            with(fixture) {
                coEvery {
                    businessClient.getAppointmentBookingContext(
                        businessId,
                        draft.employeeId,
                        userId,
                        distinctIds(draft),
                    )
                } returns Result.success(context)
                coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
                every { settings.automaticApproval } returns false
                every { settings.maxPendingRequestsPerClient } returns 3
                every { settings.requireBookable(any(), any(), any()) } just Runs
                coEvery { requestDataSource.countPendingByUser(userId, businessId) } returns 2
                coEvery { requestDataSource.create(any()) } answers { firstArg() }
                coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
                coEvery { eventProducer.send(any(), any()) } returns Unit
                mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
                transactionManager.mockTransaction()
            }

            whenn()
            val result = fixture.sut.invoke(userId, draft, isDemo = false)

            then()
            assertTrue(result.isSuccess)
            coVerifyOrder {
                fixture.settingsDataSource.getForUpdate(businessId)
                fixture.requestDataSource.countPendingByUser(userId, businessId)
                fixture.requestDataSource.create(any())
            }
        }

    @Test
    fun `should not limit pending requests when the business approves bookings automatically`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = AppointmentSettings.stub(businessId).copy(
            automaticApproval = true,
            maxPendingRequestsPerClient = 0,
        )

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { createAppointment.createBypassingPermissions(any(), any()) } returns
                Result.success(mockk())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.requestDataSource.countPendingByUser(any(), any()) }
    }

    @Test
    fun `should send event if appointment created`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val businessSnapshot = BusinessSnapshot.stub()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(any()) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(businessId) } returns businessSnapshot
            coEvery { eventProducer.send(any(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }
        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AppointmentEvent.RequestCreated::class), any()) }
    }

    @Test
    fun `should return failure when price changed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            mockValidToken(draft, "USD 0.00", durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is BookingQuoteError.PriceChanged)
    }

    @Test
    fun `should return failure when duration changed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            mockValidToken(draft, totalOf(expand(context, draft)), "999m")
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is BookingQuoteError.DurationChanged)
    }

    @Test
    fun `should return failure when services signature does not match`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)

        with(fixture) {
            coEvery { requestDataSource.reserveOfferToken("token") } returns true
            coEvery { requestDataSource.releaseOfferToken("token") } returns Unit
            val jwtVerifier = mockk<JWTVerifier>()
            val decodedJwt = mockk<DecodedJWT>()
            val servicesClaim = mockk<Claim>()
            val totalClaim = mockk<Claim>()
            val durationClaim = mockk<Claim>()
            val businessIdClaim = mockk<Claim>()
            val validator = mockk<TokenValidator>()

            every { validator.verifier } returns jwtVerifier
            every { tokenValidatorFactory.forType(any()) } returns validator
            every { jwtVerifier.verify("token") } returns decodedJwt
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_SERVICES) } returns servicesClaim
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_TOTAL) } returns totalClaim
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_DURATION) } returns durationClaim
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_BUSINESS_ID) } returns businessIdClaim
            every { servicesClaim.asList(String::class.java) } returns listOf(Uuid.random().toString())
            every { totalClaim.asString() } returns totalOf(expand(context, draft))
            every { durationClaim.asString() } returns durationOf(expand(context, draft))
            every { businessIdClaim.asString() } returns businessId.toString()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is BookingQuoteError.ServicesSignatureMiss)
        coVerify(exactly = 0) { fixture.businessClient.getAppointmentBookingContext(any(), any(), any(), any()) }
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken("token") }
    }

    @Test
    fun `should return failure when business id in token does not match request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)

        with(fixture) {
            coEvery { requestDataSource.reserveOfferToken("token") } returns true
            coEvery { requestDataSource.releaseOfferToken("token") } returns Unit
            val jwtVerifier = mockk<JWTVerifier>()
            val decodedJwt = mockk<DecodedJWT>()
            val servicesClaim = mockk<Claim>()
            val totalClaim = mockk<Claim>()
            val durationClaim = mockk<Claim>()
            val businessIdClaim = mockk<Claim>()
            val validator = mockk<TokenValidator>()

            every { validator.verifier } returns jwtVerifier
            every { tokenValidatorFactory.forType(any()) } returns validator
            every { jwtVerifier.verify("token") } returns decodedJwt
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_SERVICES) } returns servicesClaim
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_TOTAL) } returns totalClaim
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_DURATION) } returns durationClaim
            every { decodedJwt.getClaim(QuoteClaims.CLAIM_BUSINESS_ID) } returns businessIdClaim
            every { servicesClaim.asList(String::class.java) } returns flattenedIds(draft).map { it.toString() }
            every { totalClaim.asString() } returns totalOf(expand(context, draft))
            every { durationClaim.asString() } returns durationOf(expand(context, draft))
            every { businessIdClaim.asString() } returns Uuid.random().toString()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is BookingQuoteError.ServicesSignatureMiss)
        coVerify(exactly = 0) { fixture.businessClient.getAppointmentBookingContext(any(), any(), any(), any()) }
    }

    @Test
    fun `should return TokenAlreadyUsed and keep the reservation of an already reserved offer token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val draft = AppointmentRequestDraft.stub(date = futureDate)

        with(fixture) {
            coEvery { requestDataSource.reserveOfferToken("token") } returns false
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is BookingQuoteError.TokenAlreadyUsed)
        coVerify(exactly = 0) { fixture.requestDataSource.releaseOfferToken(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should keep the offer token reserved after the request is created`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val businessSnapshot = BusinessSnapshot.stub()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(any()) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns businessSnapshot
            coEvery { eventProducer.send(any(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.requestDataSource.reserveOfferToken("token") }
        coVerify(exactly = 0) { fixture.requestDataSource.releaseOfferToken(any()) }
    }

    @Test
    fun `should propagate business time zone onto the published event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val businessSnapshot = BusinessSnapshot.stub().copy(timeZone = TimeZone.of("Europe/Kyiv"))
        val eventSlot = slot<AppointmentEvent.RequestCreated>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(any()) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns businessSnapshot
            coEvery { eventProducer.send(capture(eventSlot), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent.ClientVisitBooked>(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        assertEquals(TimeZone.of("Europe/Kyiv"), eventSlot.captured.timeZone)
    }

    @Test
    fun `should carry the stored request id and its business in the request created event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val stored = mutableListOf<AppointmentRequest>()
        val eventSlot = slot<AppointmentEvent.RequestCreated>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(any()) } answers {
                firstArg<AppointmentRequest>().copy(id = Uuid.random()).also { stored += it }
            }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(capture(eventSlot), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent.ClientVisitBooked>(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        assertEquals(stored.single().id, eventSlot.captured.requestId)
        assertEquals(businessId, eventSlot.captured.businessId)
    }

    @Test
    fun `should announce the name of every requested service once per booked unit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val haircut = Service.stub(businessId = businessId, name = "Haircut")
        val beardTrim = Service.stub(businessId = businessId, name = "Beard trim")
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), listOf(haircut, beardTrim))
        val draft = draftFor(context, businessId, futureDate, counts = mapOf(haircut.id to 1, beardTrim.id to 2))
        val settings = openSettings()
        val eventSlot = slot<AppointmentEvent.RequestCreated>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(any()) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(capture(eventSlot), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent.ClientVisitBooked>(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        assertEquals(listOf("Haircut", "Beard trim", "Beard trim"), eventSlot.captured.serviceNames)
    }

    @Test
    fun `should record and announce the booking context client and its account on the request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            .let { it.copy(client = ClientRemote.stub(id = it.client.id, userId = userId)) }
        val created = slot<AppointmentRequest>()
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val eventSlot = slot<AppointmentEvent.RequestCreated>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(capture(created)) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(capture(eventSlot), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent.ClientVisitBooked>(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        assertEquals(userId, created.captured.client.userId)
        assertEquals(userId, eventSlot.captured.clientUserId)
    }

    @Test
    fun `should store and announce the requesting user as the client account of a new request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val created = slot<AppointmentRequest>()
        val eventSlot = slot<AppointmentEvent.RequestCreated>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(capture(created)) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(capture(eventSlot), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent.ClientVisitBooked>(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        assertEquals(userId, created.captured.client.userId)
        assertEquals(userId, eventSlot.captured.clientUserId)
    }

    @Test
    fun `should reject a booking request from an account that was deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val clientUserId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            .let { it.copy(client = ClientRemote.stub(id = it.client.id, userId = clientUserId)) }
        val created = slot<AppointmentRequest>()
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val eventSlot = slot<AppointmentEvent.RequestCreated>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(capture(created)) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(capture(eventSlot), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent.ClientVisitBooked>(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            coEvery { deletedUserDataSource.isDeletedForShare(userId) } returns true
            coEvery { requestDataSource.releaseOfferToken(any()) } returns Unit
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
    }

    @Test
    fun `should check the account before locking the business settings for a booking request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val clientUserId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            .let { it.copy(client = ClientRemote.stub(id = it.client.id, userId = clientUserId)) }
        val created = slot<AppointmentRequest>()
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val eventSlot = slot<AppointmentEvent.RequestCreated>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(capture(created)) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(capture(eventSlot), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent.ClientVisitBooked>(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.deletedUserDataSource.isDeletedForShare(userId)
            fixture.settingsDataSource.getForUpdate(businessId)
        }
    }

    @Test
    fun `should return failure when employee is not found in business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.failure(GetAppointmentBookingContext.Error.EmployeeNotFound())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GetAppointmentBookingContext.Error.EmployeeNotFound)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
    }

    @Test
    fun `should return failure when a service is not found in business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.failure(GetAppointmentBookingContext.Error.ServiceNotFound())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GetAppointmentBookingContext.Error.ServiceNotFound)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
    }

    @Test
    fun `should return failure when reserving the offer token fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val cacheFailure = Error.UnknownError(IllegalStateException("cache unavailable"))
        coEvery { fixture.requestDataSource.reserveOfferToken("token") } throws cacheFailure

        whenn()
        val result = fixture.sut.invoke(Uuid.random(), draft, isDemo = false)

        then()
        assertSame(cacheFailure, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.requestDataSource.releaseOfferToken(any()) }
    }

    @Test
    fun `should return failure when booking context misses a requested service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        with(fixture) {
            mockValidToken(draft, totalOf(context.services), durationOf(context.services))
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context.copy(services = emptyList()))
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isFailure)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken("token") }
    }

    @Test
    fun `should return the original failure when releasing the offer token fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val bookingFailure = GetAppointmentBookingContext.Error.EmployeeSuspended()
        with(fixture) {
            mockValidToken(draft, totalOf(context.services), durationOf(context.services))
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.failure(bookingFailure)
            coEvery { requestDataSource.releaseOfferToken("token") } throws
                Error.UnknownError(IllegalStateException("cache unavailable"))
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertSame(bookingFailure, result.exceptionOrNull())
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken("token") }
    }

    @Test
    fun `should release the offer token when the call is cancelled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        with(fixture) {
            mockValidToken(draft, totalOf(context.services), durationOf(context.services))
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } coAnswers { awaitCancellation() }
        }
        val call = launch { fixture.sut.invoke(userId, draft, isDemo = false) }
        runCurrent()

        whenn()
        call.cancelAndJoin()

        then()
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken("token") }
    }

    @Test
    fun `should reject a booking request for a client the business deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val clientUserId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            .let { it.copy(client = ClientRemote.stub(id = it.client.id, userId = clientUserId)) }
        val created = slot<AppointmentRequest>()
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val eventSlot = slot<AppointmentEvent.RequestCreated>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(capture(created)) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(capture(eventSlot), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent.ClientVisitBooked>(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            coEvery { deletedClientDataSource.isDeletedForShare(businessId, context.client.id) } returns true
            coEvery { requestDataSource.releaseOfferToken(any()) } returns Unit
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
    }

    @Test
    fun `should check the client before locking the business settings for a booking request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val clientUserId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            .let { it.copy(client = ClientRemote.stub(id = it.client.id, userId = clientUserId)) }
        val created = slot<AppointmentRequest>()
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val eventSlot = slot<AppointmentEvent.RequestCreated>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(capture(created)) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(capture(eventSlot), any()) } returns Unit
            coEvery { eventProducer.send(any<AppointmentEvent.ClientVisitBooked>(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.deletedUserDataSource.isDeletedForShare(userId)
            fixture.deletedClientDataSource.isDeletedForShare(businessId, context.client.id)
            fixture.settingsDataSource.getForUpdate(businessId)
        }
    }

    @Test
    fun `should tell the business the client has a visit until the requested appointment ends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        val businessSnapshot = BusinessSnapshot.stub()
        val created = slot<AppointmentRequest>()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { requestDataSource.create(capture(created)) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(businessId) } returns businessSnapshot
            coEvery { eventProducer.send(any(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }
        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        val request = created.captured
        coVerify(exactly = 1) {
            fixture.eventProducer.send(
                match<AppointmentEvent.ClientVisitBooked> {
                    it.businessId == businessId &&
                        it.clientId == context.client.id &&
                        it.visitEnd == request.dateEnd
                },
                any(),
            )
        }
    }

    @Test
    fun `should check the requested slot against the booked employee's schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val employeeSchedule = Schedule(
            workingDays = listOf(DayOfWeek.TUESDAY),
            workingHours = mapOf(DayOfWeek.TUESDAY to listOf(WorkHour.NINE_TO_FIVE)),
        )
        val baseContext = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val context = baseContext.copy(employee = baseContext.employee.copy(schedule = employeeSchedule))
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(draft.date, any(), employeeSchedule) } throws
                BookingScheduleError.EmployeeTimeNotAllowed(emptyList())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.EmployeeTimeNotAllowed)
        verify(exactly = 1) { settings.requireBookable(draft.date, any(), employeeSchedule) }
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
    }

    @Test
    fun `should refuse a requested day the booked employee doesn't work`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every {
                settings.requireBookable(draft.date, any(), context.employee.schedule)
            } throws BookingScheduleError.EmployeeDateNotAllowed()
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is BookingScheduleError.EmployeeDateNotAllowed)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
    }

    @Test
    fun `should pass the booked employee's schedule on when the business approves automatically`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val employeeSchedule = Schedule(
            workingDays = listOf(DayOfWeek.TUESDAY),
            workingHours = mapOf(DayOfWeek.TUESDAY to listOf(WorkHour.NINE_TO_FIVE)),
        )
        val baseContext = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val context = baseContext.copy(employee = baseContext.employee.copy(schedule = employeeSchedule))
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns true
            coEvery { createAppointment.createBypassingPermissions(any(), employeeSchedule) } returns
                Result.success(mockk())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.createAppointment.createBypassingPermissions(any(), employeeSchedule) }
    }

    @Test
    fun `should return failure when the employee has a scheduled appointment at that time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()
        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns false
            every { settings.maxPendingRequestsPerClient } returns 10
            every { settings.requireBookable(any(), any(), any()) } just Runs
            coEvery { appointmentDataSource.getEmployeeBookings(businessId, draft.employeeId, any()) } returns
                listOf(BookedRange.stub(start = futureDate, end = futureDate + 1.hours))
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is BookingConflictError.EmployeeBusy)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken("token") }
    }

    @Test
    fun `should give the offer token back and store no request when the automatic approval fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings()

        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { settings.automaticApproval } returns true
            coEvery { createAppointment.createBypassingPermissions(any(), any()) } returns
                Result.failure(BookingConflictError.EmployeeBusy(emptyList(), Duration.ZERO))
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is BookingConflictError.EmployeeBusy)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken(draft.offerToken) }
    }

    @Test
    fun `should refuse a booking request while the business has paused online booking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val settings = openSettings(paused = true)
        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            every { settings.automaticApproval } returns false
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.OnlineBookingPaused)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken("token") }
    }

    @Test
    fun `should refuse a booking request while paused even when the business approves automatically`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val businessId = Uuid.random()
            val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            val draft = draftFor(context, businessId, futureDate)
            val settings = openSettings(paused = true)
            with(fixture) {
                coEvery {
                    businessClient.getAppointmentBookingContext(
                        businessId,
                        draft.employeeId,
                        userId,
                        distinctIds(draft),
                    )
                } returns Result.success(context)
                coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
                every { settings.automaticApproval } returns true
                mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
                transactionManager.mockTransaction()
            }

            whenn()
            val result = fixture.sut.invoke(userId, draft, isDemo = false)

            then()
            assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.OnlineBookingPaused)
            coVerify(exactly = 0) { fixture.createAppointment.createBypassingPermissions(any(), any()) }
        }

    @Test
    fun `should accept booking requests again once online booking is resumed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, futureDate)
        val paused = openSettings(paused = true)
        val resumed = openSettings(paused = false)
        with(fixture) {
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returnsMany listOf(paused, resumed)
            every { paused.automaticApproval } returns false
            every { resumed.automaticApproval } returns true
            coEvery { createAppointment.createBypassingPermissions(any(), any()) } returns Result.success(mockk())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val whilePaused = fixture.sut.invoke(userId, draft, isDemo = false)
        val afterResuming = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(whilePaused.exceptionOrNull() is CreateAppointmentRequest.Error.OnlineBookingPaused)
        assertTrue(afterResuming.isSuccess)
    }

    @Test
    fun `should accept a booking request starting late on the last bookable date`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2027-03-03T23:45:00Z"))
        val settings = AppointmentSettings.stub(businessId, maxBookingDaysAhead = 2).copy(automaticApproval = true)
        with(fixture) {
            clock.now = Instant.parse("2027-03-01T10:00:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { createAppointment.createBypassingPermissions(any(), any()) } returns Result.success(mockk())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.createAppointment.createBypassingPermissions(any(), any()) }
    }

    @Test
    fun `should refuse a booking request starting the day after the last bookable date`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2027-03-04T00:00:00Z"))
        val settings = AppointmentSettings.stub(businessId, maxBookingDaysAhead = 2)
        with(fixture) {
            clock.now = Instant.parse("2027-03-01T10:00:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.BookingTooFarAhead)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken("token") }
    }

    @Test
    fun `should refuse a booking request too far ahead even when the business approves automatically`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val businessId = Uuid.random()
            val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            val draft = draftFor(context, businessId, Instant.parse("2027-03-04T00:00:00Z"))
            val settings = AppointmentSettings.stub(businessId, maxBookingDaysAhead = 2).copy(automaticApproval = true)
            with(fixture) {
                clock.now = Instant.parse("2027-03-01T10:00:00Z")
                coEvery {
                    businessClient.getAppointmentBookingContext(
                        businessId,
                        draft.employeeId,
                        userId,
                        distinctIds(draft),
                    )
                } returns Result.success(context)
                coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
                mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
                transactionManager.mockTransaction()
            }

            whenn()
            val result = fixture.sut.invoke(userId, draft, isDemo = false)

            then()
            assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.BookingTooFarAhead)
            coVerify(exactly = 0) { fixture.createAppointment.createBypassingPermissions(any(), any()) }
        }

    @Test
    fun `should count the last bookable date from today in the business time zone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2027-03-03T10:00:00Z"))
        val settings = AppointmentSettings.stub(businessId, maxBookingDaysAhead = 1)
            .copy(timeZone = TimeZone.of("Europe/Kyiv"), automaticApproval = true)
        with(fixture) {
            clock.now = Instant.parse("2027-03-01T22:30:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { createAppointment.createBypassingPermissions(any(), any()) } returns Result.success(mockk())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should book nothing for a suspended client, whether or not the business approves automatically`() =
        runUnitTest {
            given()
            val userId = Uuid.random()
            val businessId = Uuid.random()
            val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
            val draft = draftFor(context, businessId, futureDate)

            listOf(true, false).forEach { approvesAutomatically ->
                val fixture = SutFixture()
                with(fixture) {
                    transactionManager.mockTransaction()
                    mockValidToken(draft, totalOf(context.services), durationOf(context.services))
                    coEvery { settingsDataSource.getForUpdate(businessId) } returns openSettings().also {
                        every { it.automaticApproval } returns approvesAutomatically
                    }
                    coEvery {
                        businessClient.getAppointmentBookingContext(
                            businessId,
                            draft.employeeId,
                            userId,
                            distinctIds(draft),
                        )
                    } returns Result.failure(GetAppointmentBookingContext.Error.ClientSuspended())
                }

                whenn()
                val result = fixture.sut.invoke(userId, draft, isDemo = false)

                then()
                assertTrue(result.exceptionOrNull() is GetAppointmentBookingContext.Error.ClientSuspended)
                coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
                coVerify(exactly = 0) { fixture.createAppointment.createBypassingPermissions(any(), any()) }
                coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken("token") }
            }
        }

    @Test
    fun `should accept a booking request starting exactly when the notice runs out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val booked = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val context = booked.copy(employee = booked.employee.copy(schedule = Schedule()))
        val draft = draftFor(context, businessId, Instant.parse("2099-06-01T12:00:00Z"))
        val settings = AppointmentSettings.stub(businessId, minBookingNoticeMinutes = 120)
        with(fixture) {
            clock.now = Instant.parse("2099-06-01T10:00:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { requestDataSource.create(any()) } answers { firstArg() }
            coEvery { subscriptionDataSource.getBusinessSnapshot(any()) } returns BusinessSnapshot.stub()
            coEvery { eventProducer.send(any(), any()) } returns Unit
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.requestDataSource.create(any()) }
    }

    @Test
    fun `should book automatically a request starting exactly when the notice runs out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2099-06-01T12:00:00Z"))
        val settings = AppointmentSettings.stub(
            businessId,
            minBookingNoticeMinutes = 120,
        ).copy(automaticApproval = true)
        with(fixture) {
            clock.now = Instant.parse("2099-06-01T10:00:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { createAppointment.createBypassingPermissions(any(), any()) } returns Result.success(mockk())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.createAppointment.createBypassingPermissions(any(), any()) }
    }

    @Test
    fun `should refuse a booking request starting inside the notice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2099-06-01T11:59:59Z"))
        val settings = AppointmentSettings.stub(businessId, minBookingNoticeMinutes = 120)
        with(fixture) {
            clock.now = Instant.parse("2099-06-01T10:00:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.BookingTooSoon)
        coVerify(exactly = 0) { fixture.requestDataSource.create(any()) }
        coVerify(exactly = 1) { fixture.requestDataSource.releaseOfferToken("token") }
    }

    @Test
    fun `should refuse a booking request inside the notice even when the business approves automatically`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2099-06-01T11:59:59Z"))
        val settings = AppointmentSettings.stub(
            businessId,
            minBookingNoticeMinutes = 120,
        ).copy(automaticApproval = true)
        with(fixture) {
            clock.now = Instant.parse("2099-06-01T10:00:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.BookingTooSoon)
        coVerify(exactly = 0) { fixture.createAppointment.createBypassingPermissions(any(), any()) }
    }

    @Test
    fun `should report a past date rather than a short notice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2099-06-01T09:59:59Z"))
        val settings = AppointmentSettings.stub(businessId, minBookingNoticeMinutes = 120)
        with(fixture) {
            clock.now = Instant.parse("2099-06-01T10:00:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.DateInThePastNotAllowed)
    }

    @Test
    fun `should report a past date the same way without a notice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2099-06-01T09:59:59Z"))
        val settings = AppointmentSettings.stub(businessId, minBookingNoticeMinutes = 0)
        with(fixture) {
            clock.now = Instant.parse("2099-06-01T10:00:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointmentRequest.Error.DateInThePastNotAllowed)
    }

    @Test
    fun `should report a past date rather than a short notice when the business approves automatically`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val context = bookingContext(businessId, Uuid.random(), Uuid.random(), Uuid.random())
        val draft = draftFor(context, businessId, Instant.parse("2099-06-01T09:59:59Z"))
        val settings = AppointmentSettings.stub(
            businessId,
            minBookingNoticeMinutes = 120,
        ).copy(automaticApproval = true)
        with(fixture) {
            clock.now = Instant.parse("2099-06-01T10:00:00Z")
            coEvery {
                businessClient.getAppointmentBookingContext(businessId, draft.employeeId, userId, distinctIds(draft))
            } returns Result.success(context)
            coEvery { settingsDataSource.getForUpdate(businessId) } returns settings
            coEvery { createAppointment.createBypassingPermissions(any(), any()) } returns
                Result.failure(CreateAppointment.Error.DateInThePastNotAllowed())
            mockValidToken(draft, totalOf(expand(context, draft)), durationOf(expand(context, draft)))
            transactionManager.mockTransaction()
        }

        whenn()
        val result = fixture.sut.invoke(userId, draft, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is CreateAppointment.Error.DateInThePastNotAllowed)
    }
}
