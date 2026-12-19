package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentRequestServicesTable
import com.bookk.appointments.data.orm.table.AppointmentRequestTable
import com.bookk.appointments.data.orm.table.AppointmentServicesTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentServicesTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestHistoryFilter
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus.DECLINED
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus.PENDING
import com.bookk.appointments.domain.api.entity.AssignedRequestRef
import com.bookk.appointments.domain.api.entity.BookingPeriod
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.HistoryOrder
import com.bookk.appointments.domain.api.entity.OwnAppointmentRequestFilter
import com.bookk.appointments.domain.api.entity.PendingRequestRef
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.appointments.domain.api.entity.StartBounds
import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.Page
import com.bookk.core.domain.entity.PageCursor
import com.bookk.core.domain.entity.pageRequest
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentRequestDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(
            AppointmentBusinessTable,
            WorkingHoursTable,
            DayOffsTable,
            ExtraWorkDaysTable,
            AppointmentRequestTable,
            AppointmentRequestServicesTable,
            AppointmentTable,
            AppointmentServicesTable,
            PriceAdjustmentTable,
            PriceAdjustmentServicesTable,
        )
        val cacheClient = InMemoryCacheClient()
        val sut = AppointmentRequestDataSourceImpl(cacheClient, testSnapshotCipher())
        val appointmentSut = AppointmentDataSourceImpl(testSnapshotCipher())
        val now = Instant.parse("2030-06-03T08:00:00Z")
        val morning = Instant.parse("2030-06-03T10:00:00Z")
        val subscriptionSut = AppointmentSubscriptionDataSourceImpl()
        lateinit var businessId: Uuid

        suspend fun setup() {
            val snapshot = BusinessSnapshot.stub()
            suspendTransaction { subscriptionSut.attachBusiness(snapshot) }
            businessId = snapshot.id
        }

        fun buildRequest(
            userId: Uuid = Uuid.random(),
            date: Instant = Instant.fromEpochMilliseconds(0),
            employee: EmployeeSnapshot = EmployeeSnapshot.stub(),
        ) = AppointmentRequest.stub(initiatorUserId = userId, businessId = businessId, date = date, employee = employee)

        suspend fun createRequest(
            date: Instant,
            employee: EmployeeSnapshot = EmployeeSnapshot.stub(),
        ): AppointmentRequest {
            return suspendTransaction { sut.create(buildRequest(date = date, employee = employee)) }
        }

        suspend fun schedule(date: Instant, employee: EmployeeSnapshot): Appointment {
            return suspendTransaction { appointmentSut.create(buildRequest(date = date, employee = employee)) }
        }

        suspend fun blockedPage(
            employeeId: Uuid? = null,
            gap: Duration = Duration.ZERO,
            limit: Int = 10,
            after: PageCursor? = null,
        ): Page<AppointmentRequest> {
            return suspendTransaction {
                sut.getBlockedPage(businessId, employeeId, endingAfter = now, gap, pageRequest(limit, after))
            }
        }
    }

    @Test
    fun `should create request and retrieve by id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val request = fixture.buildRequest()

        whenn()
        val created = suspendTransaction { fixture.sut.create(request) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertNotNull(found)
        assertEquals(created.id, found!!.id)
        assertEquals(AppointmentRequestStatus.PENDING, found.status)
    }

    @Test
    fun `should keep the group name each requested service was booked under`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val services = listOf(ServiceSnapshot.stub(groupName = "Nails"), ServiceSnapshot.stub(groupName = "Hairstyle"))
        val request = fixture.buildRequest().copy(services = services)

        whenn()
        val created = suspendTransaction { fixture.sut.create(request) }

        then()
        val stored = suspendTransaction { fixture.sut.get(created.id) }?.services.orEmpty()
        assertEquals(services.toSet(), stored.toSet())
    }

    @Test
    fun `should return the business name with a created request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = BusinessSnapshot.stub(name = "Hair studio")
        suspendTransaction { fixture.subscriptionSut.attachBusiness(business) }
        val request = AppointmentRequest.stub(businessId = business.id)

        whenn()
        val created = suspendTransaction { fixture.sut.create(request) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals("Hair studio", created.businessName)
        assertEquals("Hair studio", found?.businessName)
    }

    @Test
    fun `should return the current business name after the business is renamed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = BusinessSnapshot.stub(name = "Hair studio")
        suspendTransaction { fixture.subscriptionSut.attachBusiness(business) }
        val created = suspendTransaction { fixture.sut.create(AppointmentRequest.stub(businessId = business.id)) }
        val renamed = business.copy(name = "Barber shop")
        suspendTransaction { fixture.subscriptionSut.updateBusiness(renamed, Clock.System.now()) }

        whenn()
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals("Barber shop", found?.businessName)
    }

    @Test
    fun `should return the name of each business with the initiator's requests`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val studio = BusinessSnapshot.stub(name = "Hair studio")
        val barber = BusinessSnapshot.stub(name = "Barber shop")
        suspendTransaction {
            fixture.subscriptionSut.attachBusiness(studio)
            fixture.subscriptionSut.attachBusiness(barber)
        }
        val atStudio = suspendTransaction {
            fixture.sut.create(AppointmentRequest.stub(initiatorUserId = userId, businessId = studio.id))
        }
        val atBarber = suspendTransaction {
            fixture.sut.create(AppointmentRequest.stub(initiatorUserId = userId, businessId = barber.id))
        }

        whenn()
        val page = suspendTransaction {
            fixture.sut.getPageOfInitiator(userId, OwnAppointmentRequestFilter(), Clock.System.now(), pageRequest())
        }

        then()
        val names = page.items.associate { it.id to it.businessName }
        assertEquals(mapOf(atStudio.id to "Hair studio", atBarber.id to "Barber shop"), names)
    }

    @Test
    fun `should load the initiator's requests across businesses with a constant number of queries`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val singleUserId = Uuid.random()
        val severalUserId = Uuid.random()
        val businesses = List(4) { BusinessSnapshot.stub() }
        suspendTransaction { businesses.forEach { fixture.subscriptionSut.attachBusiness(it) } }
        suspendTransaction {
            fixture.sut.create(AppointmentRequest.stub(initiatorUserId = singleUserId, businessId = businesses[0].id))
            businesses.drop(1).forEach {
                fixture.sut.create(AppointmentRequest.stub(initiatorUserId = severalUserId, businessId = it.id))
            }
        }
        val now = Clock.System.now()

        whenn()
        val singleQueries = suspendTransaction {
            val before = statementCount
            fixture.sut.getPageOfInitiator(singleUserId, OwnAppointmentRequestFilter(), now, pageRequest())
            statementCount - before
        }
        val severalQueries = suspendTransaction {
            val before = statementCount
            fixture.sut.getPageOfInitiator(severalUserId, OwnAppointmentRequestFilter(), now, pageRequest())
            statementCount - before
        }

        then()
        assertEquals(singleQueries, severalQueries)
    }

    @Test
    fun `should create request at the start of a declined one for the same client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        suspendTransaction { fixture.sut.decline(declined.id, "Fully booked") }

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) } }

        then()
        assertTrue(result.isSuccess)
        assertEquals(AppointmentRequestStatus.PENDING, result.getOrThrow().status)
    }

    @Test
    fun `should return null when request not found`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val found = suspendTransaction { fixture.sut.get(Uuid.random()) }

        then()
        assertNull(found)
    }

    @Test
    fun `should retrieve only pending requests of the given user in the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }
        val first = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        val second = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        val approved = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        suspendTransaction { fixture.sut.approve(approved) }
        val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        suspendTransaction { fixture.sut.decline(declined.id, "Fully booked") }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction {
            fixture.sut.create(AppointmentRequest.stub(initiatorUserId = userId, businessId = otherBusiness.id))
        }

        whenn()
        val pending = suspendTransaction { fixture.sut.getPendingByUser(userId, fixture.businessId) }

        then()
        assertEquals(setOf(first.id, second.id), pending.map { it.id }.toSet())
    }

    private suspend fun SutFixture.history(
        filter: AppointmentRequestHistoryFilter = AppointmentRequestHistoryFilter(),
        starts: StartBounds = StartBounds.OPEN,
        after: PageCursor? = null,
        limit: Int = 10,
    ): Page<AppointmentRequest> {
        return suspendTransaction { sut.getHistoryPage(businessId, filter, starts, pageRequest(limit, after)) }
    }

    @Test
    fun `should page every request of the business in any status newest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }
        val pending = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val approved = suspendTransaction {
            fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochMilliseconds(0) + 1.hours))
        }
        suspendTransaction { fixture.sut.approve(approved) }
        val declined = suspendTransaction {
            fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochMilliseconds(0) + 2.hours))
        }
        suspendTransaction { fixture.sut.decline(declined.id, "Fully booked") }
        suspendTransaction { fixture.sut.create(AppointmentRequest.stub(businessId = otherBusiness.id)) }

        whenn()
        val page = fixture.history()

        then()
        assertEquals(listOf(declined.id, approved.id, pending.id), page.items.map { it.id })
        assertNull(page.next)
    }

    @Test
    fun `should filter the request history by any of the given statuses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val pending = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val approved = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.approve(approved) }
        val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.decline(declined.id, "Fully booked") }

        whenn()
        val onlyPending = fixture.history(AppointmentRequestHistoryFilter(statuses = setOf(PENDING)))
        val pendingOrDeclined = fixture.history(AppointmentRequestHistoryFilter(statuses = setOf(PENDING, DECLINED)))

        then()
        assertEquals(listOf(pending.id), onlyPending.items.map { it.id })
        assertEquals(setOf(pending.id, declined.id), pendingOrDeclined.items.map { it.id }.toSet())
    }

    @Test
    fun `should filter the request history by employee and by client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val ofEmployee = suspendTransaction { fixture.sut.create(fixture.buildRequest(employee = employee)) }
        val other = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val byEmployee = fixture.history(AppointmentRequestHistoryFilter(employeeId = employee.id))
        val byClient = fixture.history(AppointmentRequestHistoryFilter(clientId = other.client.id))

        then()
        assertEquals(listOf(ofEmployee.id), byEmployee.items.map { it.id })
        assertEquals(listOf(other.id), byClient.items.map { it.id })
    }

    @Test
    fun `should filter the request history by reference`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val wanted = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val byReference = fixture.history(AppointmentRequestHistoryFilter(reference = wanted.reference))

        then()
        assertEquals(listOf(wanted.id), byReference.items.map { it.id })
    }

    @Test
    fun `should keep the reference a request was created with`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val request = fixture.buildRequest().copy(reference = 4_829_137)

        whenn()
        val created = suspendTransaction { fixture.sut.create(request) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals(4_829_137, created.reference)
        assertEquals(4_829_137, found?.reference)
    }

    @Test
    fun `should find a request of the business by its reference in any status`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val request = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.decline(request.id, "Fully booked") }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val found = suspendTransaction { fixture.sut.getByReference(fixture.businessId, request.reference) }

        then()
        assertEquals(request.id, found?.id)
        assertEquals(AppointmentRequestStatus.DECLINED, found?.status)
    }

    @Test
    fun `should not find a request of another business by its reference`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val request = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }

        whenn()
        val found = suspendTransaction { fixture.sut.getByReference(otherBusiness.id, request.reference) }

        then()
        assertNull(found)
    }

    @Test
    fun `should refuse a second request of the business with the same reference`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(fixture.buildRequest().copy(reference = 4_829_137)) }

        whenn()
        val result = runSuspendCatching {
            suspendTransaction { fixture.sut.create(fixture.buildRequest().copy(reference = 4_829_137)) }
        }

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should keep requests starting from the first bound and before the second`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val requests = (0 until 3).map { hour ->
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochMilliseconds(0) + hour.hours))
            }
        }
        val starts = StartBounds(from = Instant.fromEpochSeconds(3600), until = Instant.fromEpochSeconds(7200))

        whenn()
        val page = fixture.history(starts = starts)

        then()
        assertEquals(listOf(requests[1].id), page.items.map { it.id })
    }

    @Test
    fun `should page requests soonest first without gaps or repeats when they start together`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = (0 until 5).map { suspendTransaction { fixture.sut.create(fixture.buildRequest()) } }
        val filter = AppointmentRequestHistoryFilter(order = HistoryOrder.SOONEST_FIRST)

        whenn()
        val pages = mutableListOf<List<Uuid>>()
        var after: PageCursor? = null
        do {
            val page = fixture.history(filter, after = after, limit = 2)
            pages += page.items.map { it.id }
            after = page.next
        } while (after != null)

        then()
        assertEquals(listOf(2, 2, 1), pages.map { it.size })
        assertEquals(created.map { it.id }.toSet(), pages.flatten().toSet())
    }

    @Test
    fun `should count only pending requests of the given user in the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        val approved = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        suspendTransaction { fixture.sut.approve(approved) }
        val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        suspendTransaction { fixture.sut.decline(declined.id, "Fully booked") }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction {
            fixture.sut.create(AppointmentRequest.stub(initiatorUserId = userId, businessId = otherBusiness.id))
        }

        whenn()
        val count = suspendTransaction { fixture.sut.countPendingByUser(userId, fixture.businessId) }

        then()
        assertEquals(2L, count)
    }

    @Test
    fun `should retrieve only pending requests`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val pending = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.approve(pending) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val pending2 = suspendTransaction { fixture.sut.getPending(fixture.businessId) }

        then()
        assertEquals(1, pending2.size)
        assertEquals(AppointmentRequestStatus.PENDING, pending2.first().status)
    }

    @Test
    fun `should approve request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.approve(created) }
        val approved = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals(AppointmentRequestStatus.APPROVED, approved?.status)
    }

    @Test
    fun `should decline request with reason`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val declined = suspendTransaction { fixture.sut.decline(created.id, "Fully booked") }

        then()
        assertEquals(AppointmentRequestStatus.DECLINED, declined.status)
        assertEquals("Fully booked", declined.declineReason)
    }

    @Test
    fun `should mark a withdrawn request cancelled so it stops counting as pending`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }

        whenn()
        suspendTransaction { fixture.sut.withdraw(created.id) }

        then()
        assertEquals(AppointmentRequestStatus.CANCELLED, suspendTransaction { fixture.sut.get(created.id) }!!.status)
        assertEquals(0L, suspendTransaction { fixture.sut.countPendingByUser(userId, fixture.businessId) })
    }

    @Test
    fun `should delete request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.delete(created) }

        then()
        assertNull(suspendTransaction { fixture.sut.get(created.id) })
    }

    @Test
    fun `should update request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val updated = suspendTransaction { fixture.sut.update(created.copy(note = "New note")) }

        then()
        assertEquals("New note", updated.note)
    }

    @Test
    fun `should create a request that was never edited`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        then()
        assertNull(created.editedAt)
        assertNull(suspendTransaction { fixture.sut.get(created.id) }?.editedAt)
    }

    @Test
    fun `should store the edit time of an updated request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val editedAt = Instant.parse("2099-01-01T10:00:00Z")

        whenn()
        suspendTransaction { fixture.sut.update(created.copy(editedAt = editedAt)) }

        then()
        assertEquals(editedAt, suspendTransaction { fixture.sut.get(created.id) }?.editedAt)
    }

    @Test
    fun `should cancel outdated pending requests before cutoff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        // date at epoch → dateEnd = epoch + 30 min, well before now
        val created =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochMilliseconds(0))) }

        whenn()
        suspendTransaction { fixture.sut.cancelOutdated(Clock.System.now()) }

        then()
        assertEquals(AppointmentRequestStatus.CANCELLED, suspendTransaction { fixture.sut.get(created.id) }?.status)
    }

    @Test
    fun `should return the pending requests it cancelled as outdated with their employees`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val outdated = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.decline(declined.id, "Busy") }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = Clock.System.now() + 24.hours)) }

        whenn()
        val cancelled = suspendTransaction { fixture.sut.cancelOutdated(Clock.System.now()) }

        then()
        assertEquals(listOf(PendingRequestRef(outdated.id, outdated.employee.userId)), cancelled)
        assertEquals(DECLINED, suspendTransaction { fixture.sut.get(declined.id) }?.status)
    }

    @Test
    fun `should return nothing when no pending request is outdated`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = Clock.System.now() + 24.hours)) }

        whenn()
        val cancelled = suspendTransaction { fixture.sut.cancelOutdated(Clock.System.now()) }

        then()
        assertTrue(cancelled.isEmpty())
    }

    @Test
    fun `should not cancel future pending requests`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val futureDate = Clock.System.now() + 24.hours
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest(date = futureDate)) }

        whenn()
        suspendTransaction { fixture.sut.cancelOutdated(Clock.System.now()) }

        then()
        assertEquals(AppointmentRequestStatus.PENDING, suspendTransaction { fixture.sut.get(created.id) }?.status)
    }

    @Test
    fun `should reserve an offer token that is not reserved yet`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val reserved = fixture.sut.reserveOfferToken("offer-token-abc")

        then()
        assertTrue(reserved)
    }

    @Test
    fun `should refuse to reserve an offer token that is already reserved`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val token = "offer-token-abc"
        fixture.sut.reserveOfferToken(token)

        whenn()
        val reservedAgain = fixture.sut.reserveOfferToken(token)

        then()
        assertFalse(reservedAgain)
    }

    @Test
    fun `should reserve an offer token again after it is released`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val token = "offer-token-abc"
        fixture.sut.reserveOfferToken(token)

        whenn()
        fixture.sut.releaseOfferToken(token)

        then()
        assertTrue(fixture.sut.reserveOfferToken(token))
    }

    @Test
    fun `should delete requests the deleted user booked for themselves`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }

        whenn()
        suspendTransaction { fixture.sut.deleteForClientUser(userId) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertNull(found)
    }

    @Test
    fun `should keep a request the deleted user only initiated and clear their id from it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val request = fixture.buildRequest(userId = userId).let {
            it.copy(client = it.client.copy(userId = Uuid.random()))
        }
        val created = suspendTransaction { fixture.sut.create(request) }

        whenn()
        suspendTransaction { fixture.sut.deleteForClientUser(userId) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertNotNull(found)
        assertEquals(Uuid.NIL, found?.initiatorUserId)
        assertEquals(request.client, found?.client)
    }

    @Test
    fun `should delete requests where the deleted user is the client, whoever booked them`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val request = fixture.buildRequest().let { it.copy(client = it.client.copy(userId = userId)) }
        val created = suspendTransaction { fixture.sut.create(request) }

        whenn()
        suspendTransaction { fixture.sut.deleteForClientUser(userId) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertNull(found)
    }

    @Test
    fun `should delete answered requests assigned to the deleted user as employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val request = fixture.buildRequest().let {
            it.copy(employee = it.employee.copy(userId = userId))
        }
        val created = suspendTransaction { fixture.sut.create(request) }
        suspendTransaction { fixture.sut.decline(created.id, "Busy") }

        whenn()
        suspendTransaction { fixture.sut.deleteAnsweredAssignedTo(userId) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertNull(found)
    }

    @Test
    fun `should give the client ids of the requests the user made as the client only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val asClient = suspendTransaction {
            fixture.sut.create(fixture.buildRequest().let { it.copy(client = it.client.copy(userId = userId)) })
        }
        suspendTransaction {
            fixture.sut.create(fixture.buildRequest().let { it.copy(employee = it.employee.copy(userId = userId)) })
        }

        whenn()
        val clientIds = suspendTransaction { fixture.sut.getClientIdsOfUserForUpdate(userId) }

        then()
        assertEquals(setOf(asClient.client.id), clientIds)
    }

    @Test
    fun `should give the pending requests the user made as the client with another employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val pending = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        suspendTransaction { fixture.sut.decline(declined.id, "Busy") }
        suspendTransaction {
            fixture.sut.create(fixture.buildRequest(userId = userId, employee = EmployeeSnapshot.stub(userId = userId)))
        }
        suspendTransaction {
            fixture.sut.create(fixture.buildRequest(employee = EmployeeSnapshot.stub(userId = userId)))
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getPendingOfClientUserForUpdate(userId) }

        then()
        assertEquals(listOf(PendingRequestRef(pending.id, pending.employee.userId)), found)
    }

    @Test
    fun `should not delete requests belonging to other users`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val untouched = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.deleteForClientUser(userId) }
        val found = suspendTransaction { fixture.sut.get(untouched.id) }

        then()
        assertNotNull(found)
    }

    @Test
    fun `should not fail deleting requests for a user with none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.deleteForClientUser(Uuid.random()) } }

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should keep the client's user id on a request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val request = fixture.buildRequest().let { it.copy(client = it.client.copy(userId = clientUserId)) }

        whenn()
        val created = suspendTransaction { fixture.sut.create(request) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals(clientUserId, found?.client?.userId)
    }

    @Test
    fun `should read request with a row lock`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val found = suspendTransaction { fixture.sut.getForUpdate(created.id) }

        then()
        assertEquals(created.id, found?.id)
        assertEquals(AppointmentRequestStatus.PENDING, found?.status)
    }

    @Test
    fun `should return null when locking a missing request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val found = suspendTransaction { fixture.sut.getForUpdate(Uuid.random()) }

        then()
        assertNull(found)
    }

    @Test
    fun `should decline a request locked in the same transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val declined = suspendTransaction {
            fixture.sut.getForUpdate(created.id)
            fixture.sut.decline(created.id, "Fully booked")
        }

        then()
        assertEquals(AppointmentRequestStatus.DECLINED, declined.status)
        assertEquals(AppointmentRequestStatus.DECLINED, suspendTransaction { fixture.sut.get(created.id) }?.status)
    }

    @Test
    fun `should give the client's requests in the business the linked account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        val request = fixture.buildRequest().let { it.copy(client = it.client.copy(id = clientId)) }
        val created = suspendTransaction { fixture.sut.create(request) }
        val other = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.linkClientUser(fixture.businessId, clientId, userId) }

        then()
        assertEquals(userId, suspendTransaction { fixture.sut.get(created.id) }?.client?.userId)
        assertEquals(other.client.userId, suspendTransaction { fixture.sut.get(other.id) }?.client?.userId)
    }

    @Test
    fun `should move the merged client's requests in the business to the remaining client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }
        val fromClientId = Uuid.random()
        val toClientId = Uuid.random()
        val request = fixture.buildRequest()
        val merged =
            suspendTransaction { fixture.sut.create(request.copy(client = request.client.copy(id = fromClientId))) }
        val unrelated = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val inOtherBusiness = suspendTransaction {
            fixture.sut.create(
                fixture.buildRequest().copy(
                    businessId = otherBusiness.id,
                    client = request.client.copy(id = fromClientId),
                ),
            )
        }

        whenn()
        suspendTransaction { fixture.sut.reassignClients(fixture.businessId, listOf(fromClientId), toClientId) }

        then()
        assertEquals(toClientId, suspendTransaction { fixture.sut.get(merged.id) }?.client?.id)
        assertEquals(unrelated.client.id, suspendTransaction { fixture.sut.get(unrelated.id) }?.client?.id)
        assertEquals(fromClientId, suspendTransaction { fixture.sut.get(inOtherBusiness.id) }?.client?.id)
    }

    @Test
    fun `should give the deleted client's pending requests in the business with their employees`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val pending = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest().copy(client = pending.client)) }
        suspendTransaction { fixture.sut.decline(declined.id, "Busy") }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }
        suspendTransaction {
            fixture.sut.create(fixture.buildRequest().copy(businessId = otherBusiness.id, client = pending.client))
        }

        whenn()
        val found =
            suspendTransaction { fixture.sut.getPendingOfClientForUpdate(fixture.businessId, pending.client.id) }

        then()
        assertEquals(listOf(PendingRequestRef(pending.id, pending.employee.userId)), found)
    }

    @Test
    fun `should delete the deleted client's requests in the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.deleteForClient(fixture.businessId, created.client.id) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertNull(found)
    }

    @Test
    fun `should keep requests of other clients and of another business when deleting a client's`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val deleted = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val otherClient = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }
        val inOtherBusiness = suspendTransaction {
            fixture.sut.create(fixture.buildRequest().copy(businessId = otherBusiness.id, client = deleted.client))
        }

        whenn()
        suspendTransaction { fixture.sut.deleteForClient(fixture.businessId, deleted.client.id) }

        then()
        assertNotNull(suspendTransaction { fixture.sut.get(otherClient.id) })
        assertNotNull(suspendTransaction { fixture.sut.get(inOtherBusiness.id) })
    }

    @Test
    fun `should delete requests whose slot ended before the cutoff whatever their status`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val pending =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochMilliseconds(0))) }
        val declined = suspendTransaction {
            fixture.sut.create(
                fixture.buildRequest(
                    date =
                    Instant.fromEpochMilliseconds(0) + 2.hours,
                ),
            )
        }
        suspendTransaction { fixture.sut.decline(declined.id, "Fully booked") }

        whenn()
        suspendTransaction { fixture.sut.deleteEndedBefore(Clock.System.now() - 60.days) }

        then()
        assertNull(suspendTransaction { fixture.sut.get(pending.id) })
        assertNull(suspendTransaction { fixture.sut.get(declined.id) })
    }

    @Test
    fun `should keep requests whose slot ended after the cutoff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val recent =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = Clock.System.now() - 30.days)) }

        whenn()
        suspendTransaction { fixture.sut.deleteEndedBefore(Clock.System.now() - 60.days) }

        then()
        assertNotNull(suspendTransaction { fixture.sut.get(recent.id) })
    }

    @Test
    fun `should give the user's nearest pending requests that have not started across businesses, soonest first`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val otherBusiness = BusinessSnapshot.stub()
            suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }
            val userId = Uuid.random()
            val now = Clock.System.now()
            val latest = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 72.hours)) }
            val later = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 2.hours)) }
            val nearestRequest = fixture.buildRequest(userId, now + 1.hours).copy(businessId = otherBusiness.id)
            val nearest = suspendTransaction { fixture.sut.create(nearestRequest) }

            whenn()
            val found = suspendTransaction { fixture.sut.getUpcomingPendingOfUser(userId, now, limit = 2) }

            then()
            assertEquals(listOf(nearest.id, later.id), found.map { it.id })
            assertFalse(latest.id in found.map { it.id })
        }

    @Test
    fun `should not give started, answered or other users' requests as upcoming`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val now = Clock.System.now()
        suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now - 2.hours)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now - 10.minutes)) }
        val approved = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 1.hours)) }
        val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 2.hours)) }
        val withdrawn = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 3.hours)) }
        suspendTransaction {
            fixture.sut.approve(approved)
            fixture.sut.decline(declined.id, "Fully booked")
            fixture.sut.withdraw(withdrawn.id)
            fixture.sut.create(fixture.buildRequest(date = now + 4.hours))
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingPendingOfUser(userId, now, limit = 2) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should load upcoming requests with their services and client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val now = Clock.System.now()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 1.hours)) }

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingPendingOfUser(userId, now, limit = 2) }

        then()
        assertEquals(listOf(created), found)
    }

    @Test
    fun `should page every request the user made across businesses, newest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }
        val userId = Uuid.random()
        val now = Clock.System.now()
        val past = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now - 48.hours)) }
        val upcomingRequest = fixture.buildRequest(userId, now + 1.hours).copy(businessId = otherBusiness.id)
        val upcoming = suspendTransaction { fixture.sut.create(upcomingRequest) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 2.hours)) }

        whenn()
        val page = suspendTransaction {
            fixture.sut.getPageOfInitiator(userId, OwnAppointmentRequestFilter(), now, pageRequest(limit = 10))
        }

        then()
        assertEquals(listOf(upcoming.id, past.id), page.items.map { it.id })
        assertNull(page.next)
    }

    @Test
    fun `should page the user's requests that have not started, soonest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val now = Clock.System.now()
        val later = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 72.hours)) }
        val sooner = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 1.hours)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now - 10.minutes)) }
        val filter = OwnAppointmentRequestFilter(period = BookingPeriod.UPCOMING)

        whenn()
        val page = suspendTransaction { fixture.sut.getPageOfInitiator(userId, filter, now, pageRequest(limit = 10)) }

        then()
        assertEquals(listOf(sooner.id, later.id), page.items.map { it.id })
    }

    @Test
    fun `should page the user's requests that have started, newest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val now = Clock.System.now()
        val older = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now - 48.hours)) }
        val newer = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now - 10.minutes)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 1.hours)) }
        val filter = OwnAppointmentRequestFilter(period = BookingPeriod.PAST)

        whenn()
        val page = suspendTransaction { fixture.sut.getPageOfInitiator(userId, filter, now, pageRequest(limit = 10)) }

        then()
        assertEquals(listOf(newer.id, older.id), page.items.map { it.id })
    }

    @Test
    fun `should page only the user's requests in the given statuses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val now = Clock.System.now()
        val pending = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 1.hours)) }
        val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 2.hours)) }
        val withdrawn = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 3.hours)) }
        suspendTransaction {
            fixture.sut.decline(declined.id, "Fully booked")
            fixture.sut.withdraw(withdrawn.id)
        }
        val filter = OwnAppointmentRequestFilter(
            statuses = setOf(AppointmentRequestStatus.PENDING, AppointmentRequestStatus.DECLINED),
        )

        whenn()
        val page = suspendTransaction { fixture.sut.getPageOfInitiator(userId, filter, now, pageRequest(limit = 10)) }

        then()
        assertEquals(listOf(declined.id, pending.id), page.items.map { it.id })
    }

    @Test
    fun `should page only the user's requests with the given reference`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val now = Clock.System.now()
        val wanted = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 1.hours)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 2.hours)) }
        val filter = OwnAppointmentRequestFilter(reference = wanted.reference)

        whenn()
        val page = suspendTransaction { fixture.sut.getPageOfInitiator(userId, filter, now, pageRequest(limit = 10)) }

        then()
        assertEquals(listOf(wanted.id), page.items.map { it.id })
    }

    @Test
    fun `should page the user's requests starting at the same time without gaps or repeats`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val now = Clock.System.now()
        val created = (0 until 5).map {
            suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, now + 1.hours)) }
        }

        whenn()
        val pages = mutableListOf<List<Uuid>>()
        var after: PageCursor? = null
        do {
            val page = suspendTransaction {
                fixture.sut.getPageOfInitiator(
                    userId,
                    OwnAppointmentRequestFilter(period = BookingPeriod.UPCOMING),
                    now,
                    pageRequest(limit = 2, after = after),
                )
            }
            pages += page.items.map { it.id }
            after = page.next
        } while (after != null)

        then()
        assertEquals(listOf(2, 2, 1), pages.map { it.size })
        assertEquals(created.map { it.id }.toSet(), pages.flatten().toSet())
    }

    @Test
    fun `should load the user's page of requests with their services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId, Clock.System.now())) }

        whenn()
        val page = suspendTransaction {
            fixture.sut.getPageOfInitiator(
                userId,
                OwnAppointmentRequestFilter(),
                Clock.System.now(),
                pageRequest(limit = 10),
            )
        }

        then()
        assertEquals(created.services, page.items.single().services)
    }

    @Test
    fun `should stamp the creation time and no resolution time on a created request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val sent = fixture.buildRequest().copy(
            createdAt = Instant.fromEpochMilliseconds(0),
            resolvedAt = Instant.fromEpochMilliseconds(0),
        )
        val before = Clock.System.now()

        whenn()
        val created = suspendTransaction { fixture.sut.create(sent) }

        then()
        val after = Clock.System.now()
        val found = suspendTransaction { fixture.sut.get(created.id) }!!
        assertStampedBetween(before, after, created.createdAt)
        assertStampedBetween(before, after, found.createdAt)
        assertNull(found.resolvedAt)
    }

    @Test
    fun `should keep the creation time when updating a request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val stored = suspendTransaction { fixture.sut.get(created.id) }!!

        whenn()
        suspendTransaction { fixture.sut.update(stored.copy(note = "New note", createdAt = Clock.System.now())) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }!!
        assertEquals(stored.createdAt, found.createdAt)
        assertNull(found.resolvedAt)
    }

    @Test
    fun `should stamp the resolution time when approving a request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val before = Clock.System.now()

        whenn()
        suspendTransaction { fixture.sut.approve(created) }

        then()
        val after = Clock.System.now()
        assertStampedBetween(before, after, suspendTransaction { fixture.sut.get(created.id) }?.resolvedAt)
    }

    @Test
    fun `should stamp the resolution time when declining a request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val before = Clock.System.now()

        whenn()
        val declined = suspendTransaction { fixture.sut.decline(created.id, "Fully booked") }

        then()
        val after = Clock.System.now()
        assertStampedBetween(before, after, declined.resolvedAt)
        assertStampedBetween(before, after, suspendTransaction { fixture.sut.get(created.id) }?.resolvedAt)
    }

    @Test
    fun `should stamp the resolution time when withdrawing a request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val before = Clock.System.now()

        whenn()
        suspendTransaction { fixture.sut.withdraw(created.id) }

        then()
        val after = Clock.System.now()
        assertStampedBetween(before, after, suspendTransaction { fixture.sut.get(created.id) }?.resolvedAt)
    }

    @Test
    fun `should stamp the resolution time when cancelling outdated requests`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val outdated = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val future = suspendTransaction {
            fixture.sut.create(fixture.buildRequest(date = Clock.System.now() + 24.hours))
        }
        val before = Clock.System.now()

        whenn()
        suspendTransaction { fixture.sut.cancelOutdated(Clock.System.now()) }

        then()
        val after = Clock.System.now()
        assertStampedBetween(before, after, suspendTransaction { fixture.sut.get(outdated.id) }?.resolvedAt)
        assertNull(suspendTransaction { fixture.sut.get(future.id) }?.resolvedAt)
    }

    @Test
    fun `should give the pending requests assigned to the user for other clients with business and employee`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val userId = Uuid.random()
            val employee = EmployeeSnapshot.stub(userId = userId)
            val pending = suspendTransaction { fixture.sut.create(fixture.buildRequest(employee = employee)) }
            val declined = suspendTransaction { fixture.sut.create(fixture.buildRequest(employee = employee)) }
            suspendTransaction { fixture.sut.decline(declined.id, "Busy") }
            suspendTransaction {
                val own = fixture.buildRequest(employee = employee)
                fixture.sut.create(own.copy(client = own.client.copy(userId = userId)))
            }
            suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

            whenn()
            val found = suspendTransaction { fixture.sut.getPendingAssignedToUserForUpdate(userId) }

            then()
            assertEquals(listOf(AssignedRequestRef(pending.id, fixture.businessId, employee.id)), found)
        }

    @Test
    fun `should keep the pending requests assigned to the deleted employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val employee = EmployeeSnapshot.stub(userId = userId)
        val pending = suspendTransaction { fixture.sut.create(fixture.buildRequest(employee = employee)) }

        whenn()
        suspendTransaction { fixture.sut.deleteAnsweredAssignedTo(userId) }

        then()
        assertEquals(PENDING, suspendTransaction { fixture.sut.get(pending.id) }?.status)
    }

    @Test
    fun `should stamp the requests left without employee and only those`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val left = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val assigned = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.markEmployeeRemoved(listOf(left.id)) }

        then()
        val stamps = suspendTransaction {
            AppointmentRequestTable.select(AppointmentRequestTable.id, AppointmentRequestTable.employeeRemovedAt)
                .associate { it[AppointmentRequestTable.id].value to it[AppointmentRequestTable.employeeRemovedAt] }
        }
        assertNotNull(stamps[left.id])
        assertNull(stamps[assigned.id])
    }

    @Test
    fun `should clear the stamp when a request left without employee gets another employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val left = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val kept = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markEmployeeRemoved(listOf(left.id, kept.id)) }

        whenn()
        suspendTransaction { fixture.sut.update(left.copy(employee = EmployeeSnapshot.stub())) }
        suspendTransaction { fixture.sut.update(kept.copy(note = "Call the client")) }

        then()
        val stamps = suspendTransaction {
            AppointmentRequestTable.select(AppointmentRequestTable.id, AppointmentRequestTable.employeeRemovedAt)
                .associate { it[AppointmentRequestTable.id].value to it[AppointmentRequestTable.employeeRemovedAt] }
        }
        assertNull(stamps[left.id])
        assertNotNull(stamps[kept.id])
    }

    @Test
    fun `should keep the requests of other employees and the deleted employee's requests as client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val otherEmployee = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.decline(otherEmployee.id, "Busy") }
        val asClient = suspendTransaction {
            fixture.sut.create(fixture.buildRequest().let { it.copy(client = it.client.copy(userId = userId)) })
        }

        whenn()
        suspendTransaction { fixture.sut.deleteAnsweredAssignedTo(userId) }

        then()
        assertNotNull(suspendTransaction { fixture.sut.get(otherEmployee.id) })
        assertNotNull(suspendTransaction { fixture.sut.get(asClient.id) })
    }

    @Test
    fun `should keep requests assigned to the deleted user when erasing them as client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val assigned = suspendTransaction {
            fixture.sut.create(fixture.buildRequest(employee = EmployeeSnapshot.stub(userId = userId)))
        }
        suspendTransaction { fixture.sut.decline(assigned.id, "Busy") }

        whenn()
        suspendTransaction { fixture.sut.deleteForClientUser(userId) }

        then()
        assertNotNull(suspendTransaction { fixture.sut.get(assigned.id) })
    }

    @Test
    fun `should lock the employee's pending requests in the business that start later, earliest first`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val now = Clock.System.now()
            val employee = EmployeeSnapshot.stub()
            val later = suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = now + 48.hours, employee = employee))
            }
            val sooner = suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee))
            }
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now - 24.hours, employee = employee)) }
            val declined = suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee))
            }
            suspendTransaction { fixture.sut.decline(declined.id, "Busy") }
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours)) }

            whenn()
            val found = suspendTransaction {
                fixture.sut.getPendingIdsOfEmployeeForUpdate(fixture.businessId, employee.id, now)
            }

            then()
            assertEquals(listOf(sooner.id, later.id), found)
        }

    @Test
    fun `should count only the employee's pending requests in the business that start later`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val employee = EmployeeSnapshot.stub()
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 48.hours, employee = employee)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now - 24.hours, employee = employee)) }
        val declined = suspendTransaction {
            fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee))
        }
        suspendTransaction { fixture.sut.decline(declined.id, "Busy") }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours)) }

        whenn()
        val count = suspendTransaction { fixture.sut.countPendingOfEmployee(fixture.businessId, employee.id, now) }

        then()
        assertEquals(2L, count)
    }

    @Test
    fun `should not count the employee's pending requests in another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val employee = EmployeeSnapshot.stub()
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee)) }

        whenn()
        val count = suspendTransaction { fixture.sut.countPendingOfEmployee(Uuid.random(), employee.id, now) }

        then()
        assertEquals(0L, count)
    }

    @Test
    fun `should read requests by their ids with their services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val first = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val second = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val found = suspendTransaction { fixture.sut.getAllByIds(listOf(first.id, second.id)) }

        then()
        assertEquals(setOf(first.id, second.id), found.map { it.id }.toSet())
        assertEquals(first.services, found.single { it.id == first.id }.services)
    }

    @Test
    fun `should move requests to another employee and clear the removed employee mark`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val left = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markEmployeeRemoved(listOf(left.id)) }
        val target = EmployeeSnapshot.stub()

        whenn()
        suspendTransaction { fixture.sut.moveToEmployee(fixture.businessId, listOf(left.id), target) }

        then()
        assertEquals(target, suspendTransaction { fixture.sut.get(left.id) }?.employee)
        val marks = suspendTransaction {
            AppointmentRequestTable.select(AppointmentRequestTable.id, AppointmentRequestTable.employeeRemovedAt)
                .associate { it[AppointmentRequestTable.id].value to it[AppointmentRequestTable.employeeRemovedAt] }
        }
        assertNull(marks.getValue(left.id))
    }

    @Test
    fun `should mark a request moved to another employee as edited`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val before = Clock.System.now() - 1.milliseconds

        whenn()
        suspendTransaction {
            fixture.sut.moveToEmployee(fixture.businessId, listOf(created.id), EmployeeSnapshot.stub())
        }

        then()
        val editedAt = suspendTransaction { fixture.sut.get(created.id) }?.editedAt
        assertTrue(editedAt != null && editedAt in before..Clock.System.now())
    }

    @Test
    fun `should not move a request of another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.moveToEmployee(Uuid.random(), listOf(created.id), EmployeeSnapshot.stub()) }

        then()
        assertEquals(created.employee, suspendTransaction { fixture.sut.get(created.id) }?.employee)
    }

    @Test
    fun `should page the pending requests overlapping a scheduled appointment of their employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        fixture.schedule(fixture.morning, employee)
        val blocked = fixture.createRequest(fixture.morning + 15.minutes, employee)
        fixture.createRequest(fixture.morning + 15.minutes)
        fixture.createRequest(fixture.morning + 30.minutes, employee)
        val cancelled = fixture.schedule(fixture.morning + 3.hours, employee)
        suspendTransaction { fixture.appointmentSut.cancel(cancelled.id, "Client called") }
        fixture.createRequest(fixture.morning + 3.hours, employee)

        whenn()
        val page = fixture.blockedPage()

        then()
        assertEquals(listOf(blocked.id), page.items.map { it.id })
        assertNull(page.next)
    }

    @Test
    fun `should count a scheduled appointment within the break around a request as blocking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        fixture.schedule(fixture.morning, employee)
        val withinBreak = fixture.createRequest(fixture.morning + 40.minutes, employee)
        fixture.createRequest(fixture.morning + 45.minutes, employee)
        val endingWithinBreak = fixture.createRequest(fixture.morning - 40.minutes, employee)
        fixture.createRequest(fixture.morning - 45.minutes, employee)

        whenn()
        val page = fixture.blockedPage(gap = 15.minutes)

        then()
        assertEquals(listOf(endingWithinBreak.id, withinBreak.id), page.items.map { it.id })
    }

    @Test
    fun `should not page answered, ended or other businesses' requests as blocked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        fixture.schedule(fixture.now - 1.hours, employee)
        fixture.schedule(fixture.morning, employee)
        fixture.createRequest(fixture.now - 1.hours, employee)
        val declined = fixture.createRequest(fixture.morning, employee)
        suspendTransaction { fixture.sut.decline(declined.id, "Fully booked") }
        val otherBusiness = BusinessSnapshot.stub()
        suspendTransaction { fixture.subscriptionSut.attachBusiness(otherBusiness) }
        val ofOtherBusiness = fixture.buildRequest(date = fixture.morning, employee = employee)
        suspendTransaction { fixture.sut.create(ofOtherBusiness.copy(businessId = otherBusiness.id)) }

        whenn()
        val page = fixture.blockedPage()

        then()
        assertTrue(page.items.isEmpty())
    }

    @Test
    fun `should page one employee's blocked requests when filtered by employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val other = EmployeeSnapshot.stub()
        fixture.schedule(fixture.morning, employee)
        fixture.schedule(fixture.morning, other)
        val ofEmployee = fixture.createRequest(fixture.morning, employee)
        fixture.createRequest(fixture.morning, other)

        whenn()
        val page = fixture.blockedPage(employeeId = employee.id)

        then()
        assertEquals(listOf(ofEmployee.id), page.items.map { it.id })
    }

    @Test
    fun `should page blocked requests soonest first and continue after the cursor`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val starts = listOf(0, 2, 4).map { fixture.morning + it.hours }
        starts.forEach { fixture.schedule(it, employee) }
        val blocked = starts
            .reversed()
            .map { fixture.createRequest(it, employee) }
            .reversed()

        whenn()
        val first = fixture.blockedPage(limit = 2)
        val second = fixture.blockedPage(limit = 2, after = first.next)

        then()
        assertEquals(blocked.take(2).map { it.id }, first.items.map { it.id })
        assertEquals(PageCursor(after = blocked[1].date, id = blocked[1].id), first.next)
        assertEquals(listOf(blocked[2].id), second.items.map { it.id })
        assertNull(second.next)
    }

    @Test
    fun `should load the blocked requests with their services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        fixture.schedule(fixture.morning, employee)
        val blocked = fixture.createRequest(fixture.morning, employee)

        whenn()
        val page = fixture.blockedPage()

        then()
        assertEquals(blocked.services, page.items.single().services)
    }
}
