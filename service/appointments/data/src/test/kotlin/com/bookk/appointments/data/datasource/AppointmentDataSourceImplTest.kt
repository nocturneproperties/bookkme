package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentServicesTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentServicesTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentTable
import com.bookk.appointments.data.orm.table.SettingsTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.AdditionalService
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentCompletedBy
import com.bookk.appointments.domain.api.entity.AppointmentHistoryFilter
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BookingPeriod
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.HistoryOrder
import com.bookk.appointments.domain.api.entity.OwnAppointmentFilter
import com.bookk.appointments.domain.api.entity.PriceAdjustment
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.appointments.domain.api.entity.StartBounds
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.Page
import com.bookk.core.domain.entity.PageCursor
import com.bookk.core.domain.entity.pageRequest
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.TimeZone
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(
            AppointmentBusinessTable,
            WorkingHoursTable,
            DayOffsTable,
            ExtraWorkDaysTable,
            SettingsTable,
            AppointmentTable,
            AppointmentServicesTable,
            PriceAdjustmentTable,
            PriceAdjustmentServicesTable,
        )
        val sut = AppointmentDataSourceImpl(testSnapshotCipher())
        val subscriptionSut = AppointmentSubscriptionDataSourceImpl()
        val settingsSut = AppointmentSettingsDataSourceImpl()
        lateinit var businessId: Uuid

        suspend fun setup(automaticCompletion: Boolean = true, timeZone: TimeZone = TimeZone.UTC) {
            businessId = attachBusiness(automaticCompletion, timeZone)
        }

        suspend fun attachBusiness(automaticCompletion: Boolean, timeZone: TimeZone = TimeZone.UTC): Uuid {
            val snapshot = BusinessSnapshot.stub(timeZone = timeZone)
            suspendTransaction {
                subscriptionSut.attachBusiness(snapshot)
                settingsSut.create(
                    AppointmentSettings.stub(snapshot.id).copy(automaticCompletion = automaticCompletion),
                )
            }
            return snapshot.id
        }

        fun buildRequest(
            userId: Uuid = Uuid.random(),
            date: Instant = Instant.fromEpochMilliseconds(0),
            employee: EmployeeSnapshot = EmployeeSnapshot.stub(),
        ) = AppointmentRequest.stub(initiatorUserId = userId, businessId = businessId, date = date, employee = employee)

        suspend fun createForClientUser(
            clientUserId: Uuid,
            date: Instant,
            businessId: Uuid = this.businessId,
        ): Appointment {
            val request = buildRequest(date = date).copy(businessId = businessId)
            return suspendTransaction { sut.create(request.copy(client = request.client.copy(userId = clientUserId))) }
        }

        suspend fun schedule(date: Instant, employee: EmployeeSnapshot): Appointment {
            return suspendTransaction { sut.create(buildRequest(date = date, employee = employee)) }
        }
    }

    @Test
    fun `should create appointment from request and retrieve by id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val request = fixture.buildRequest()

        whenn()
        val created = suspendTransaction { fixture.sut.create(request) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertNotNull(found)
        assertEquals(created.id, found.id)
        assertEquals(fixture.businessId, found.businessId)
        assertEquals(AppointmentStatus.SCHEDULED, found.status)
    }

    @Test
    fun `should carry the request's reference over to the appointment approved from it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val request = fixture.buildRequest().copy(reference = 4_829_137)

        whenn()
        val created = suspendTransaction { fixture.sut.create(request) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals(4_829_137, created.reference)
        assertEquals(4_829_137, found.reference)
    }

    @Test
    fun `should keep the reference an appointment booked without a request was created with`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val appointment = Appointment.stub(businessId = fixture.businessId, reference = 4_829_137)

        whenn()
        val created = suspendTransaction { fixture.sut.create(appointment) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals(4_829_137, created.reference)
        assertEquals(4_829_137, found.reference)
    }

    @Test
    fun `should find an appointment of the business by its reference`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val appointment = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val found = suspendTransaction { fixture.sut.getByReference(fixture.businessId, appointment.reference) }

        then()
        assertEquals(appointment.id, found?.id)
        assertEquals(appointment.services, found?.services)
    }

    @Test
    fun `should not find an appointment of another business by its reference`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val appointment = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)

        whenn()
        val found = suspendTransaction { fixture.sut.getByReference(otherBusinessId, appointment.reference) }

        then()
        assertNull(found)
    }

    @Test
    fun `should refuse a second appointment of the business with the same reference`() = runUnitTest {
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
    fun `should page only the client's own appointments with the given reference`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val wanted = fixture.createForClientUser(clientUserId, now + 1.hours)
        fixture.createForClientUser(clientUserId, now + 2.hours)
        val filter = OwnAppointmentFilter(reference = wanted.reference)

        whenn()
        val page = suspendTransaction { fixture.sut.getPageOfClientUser(clientUserId, filter, now, pageRequest()) }

        then()
        assertEquals(listOf(wanted.id), page.items.map { it.id })
    }

    @Test
    fun `should keep the group name each service was booked under`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val services = listOf(ServiceSnapshot.stub(groupName = "Nails"), ServiceSnapshot.stub(groupName = "Hairstyle"))
        val request = fixture.buildRequest().copy(services = services)

        whenn()
        val created = suspendTransaction { fixture.sut.create(request) }

        then()
        val stored = suspendTransaction { fixture.sut.get(created.id) }.services
        assertEquals(services.toSet(), stored.toSet())
    }

    @Test
    fun `should retrieve appointment for update by id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val found = suspendTransaction { fixture.sut.getForUpdate(created.id) }

        then()
        assertEquals(created.id, found.id)
        assertEquals(AppointmentStatus.SCHEDULED, found.status)
    }

    @Test
    fun `should lock the appointment row when retrieving it for update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val capturedSql = CapturingSqlLogger()

        whenn()
        suspendTransaction {
            addLogger(capturedSql)
            fixture.sut.getForUpdate(created.id)
        }

        then()
        val selects = capturedSql.statements.filter { it.startsWith("SELECT", ignoreCase = true) }
        assertTrue(selects.any { it.contains("FOR UPDATE", ignoreCase = true) })
    }

    @Test
    fun `should throw not found when retrieving missing appointment for update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.getForUpdate(Uuid.random()) } }

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should create appointment from appointment entity`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val appointment = Appointment.stub(businessId = fixture.businessId)

        whenn()
        val created = suspendTransaction { fixture.sut.create(appointment) }

        then()
        assertNotNull(created)
        assertEquals(fixture.businessId, created.businessId)
    }

    @Test
    fun `should return the business name with an appointment created from a request`() = runUnitTest {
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
        assertEquals("Hair studio", found.businessName)
    }

    @Test
    fun `should return the business name with an appointment created from an appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = BusinessSnapshot.stub(name = "Hair studio")
        suspendTransaction { fixture.subscriptionSut.attachBusiness(business) }
        val appointment = Appointment.stub(businessId = business.id)

        whenn()
        val created = suspendTransaction { fixture.sut.create(appointment) }

        then()
        assertEquals("Hair studio", created.businessName)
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
        assertEquals("Barber shop", found.businessName)
    }

    @Test
    fun `should return the name of each business with the client's appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val studio = BusinessSnapshot.stub(name = "Hair studio")
        val barber = BusinessSnapshot.stub(name = "Barber shop")
        suspendTransaction {
            fixture.subscriptionSut.attachBusiness(studio)
            fixture.subscriptionSut.attachBusiness(barber)
        }
        val atStudio = fixture.createForClientUser(clientUserId, Instant.fromEpochMilliseconds(0), studio.id)
        val atBarber = fixture.createForClientUser(clientUserId, Instant.fromEpochMilliseconds(0), barber.id)

        whenn()
        val page = suspendTransaction {
            fixture.sut.getPageOfClientUser(clientUserId, OwnAppointmentFilter(), Clock.System.now(), pageRequest())
        }

        then()
        val names = page.items.associate { it.id to it.businessName }
        assertEquals(mapOf(atStudio.id to "Hair studio", atBarber.id to "Barber shop"), names)
    }

    @Test
    fun `should load the client's appointments across businesses with a constant number of queries`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val singleUserId = Uuid.random()
            val severalUserId = Uuid.random()
            fixture.createForClientUser(
                singleUserId,
                Instant.fromEpochMilliseconds(0),
                fixture.attachBusiness(automaticCompletion = true),
            )
            repeat(3) {
                fixture.createForClientUser(
                    severalUserId,
                    Instant.fromEpochMilliseconds(0),
                    fixture.attachBusiness(automaticCompletion = true),
                )
            }
            val now = Clock.System.now()

            whenn()
            val singleQueries = countStatements {
                fixture.sut.getPageOfClientUser(singleUserId, OwnAppointmentFilter(), now, pageRequest())
            }
            val severalQueries = countStatements {
                fixture.sut.getPageOfClientUser(severalUserId, OwnAppointmentFilter(), now, pageRequest())
            }

            then()
            assertEquals(singleQueries, severalQueries)
        }

    @Test
    fun `should retrieve all appointments for business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val all = suspendTransaction { fixture.sut.getAll(fixture.businessId) }

        then()
        assertEquals(2, all.size)
    }

    @Test
    fun `should return empty list when no appointments exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val all = suspendTransaction { fixture.sut.getAll(fixture.businessId) }

        then()
        assertTrue(all.isEmpty())
    }

    @Test
    fun `should update appointment note`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val updated = suspendTransaction { fixture.sut.update(created.copy(note = "Updated note")) }

        then()
        assertEquals("Updated note", updated.note)
    }

    @Test
    fun `should ignore status when updating appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(created.copy(note = "Updated note", status = AppointmentStatus.COMPLETED))
        }

        then()
        assertEquals(AppointmentStatus.SCHEDULED, updated.status)
        assertEquals("Updated note", updated.note)
        assertEquals(AppointmentStatus.SCHEDULED, suspendTransaction { fixture.sut.get(created.id) }.status)
    }

    @Test
    fun `should return the stored services after updating appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val newServices = listOf(ServiceSnapshot.stub(), ServiceSnapshot.stub())

        whenn()
        val updated = suspendTransaction { fixture.sut.update(created.copy(services = newServices)) }

        then()
        assertEquals(newServices.map { it.id }.toSet(), updated.services.map { it.id }.toSet())
        assertEquals(
            newServices.map {
                it.id
            }.toSet(),
            suspendTransaction { fixture.sut.get(created.id) }.services.map { it.id }.toSet(),
        )
    }

    @Test
    fun `should return the latest services when updating twice in one transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val latestServices = listOf(ServiceSnapshot.stub(), ServiceSnapshot.stub())

        whenn()
        val updated = suspendTransaction {
            fixture.sut.update(created.copy(services = listOf(ServiceSnapshot.stub())))
            fixture.sut.update(created.copy(services = latestServices))
        }

        then()
        assertEquals(latestServices.map { it.id }.toSet(), updated.services.map { it.id }.toSet())
    }

    @Test
    fun `should throw not found when updating missing appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result =
            runCatching { suspendTransaction { fixture.sut.update(Appointment.stub(businessId = fixture.businessId)) } }

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should create appointment at the start of a cancelled one for the same client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val cancelled = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }
        suspendTransaction { fixture.sut.cancel(cancelled.id, "Reason") }

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) } }

        then()
        assertTrue(result.isSuccess)
        assertEquals(AppointmentStatus.SCHEDULED, result.getOrThrow().status)
    }

    @Test
    fun `should reschedule appointment to the start of a cancelled one for the same client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val cancelledStart = Instant.fromEpochMilliseconds(0)
        val cancelled =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId, date = cancelledStart)) }
        suspendTransaction { fixture.sut.cancel(cancelled.id, "Reason") }
        val scheduled = suspendTransaction {
            fixture.sut.create(
                fixture.buildRequest(
                    userId = userId,
                    date =
                    cancelledStart + 2.hours,
                ),
            )
        }

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.update(scheduled.copy(date = cancelledStart)) } }

        then()
        assertTrue(result.isSuccess)
        assertEquals(cancelledStart, suspendTransaction { fixture.sut.get(scheduled.id) }.date)
    }

    @Test
    fun `should cancel appointment with reason`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val cancelled = suspendTransaction { fixture.sut.cancel(created.id, "Client no-show") }

        then()
        assertEquals(AppointmentStatus.CANCELLED, cancelled.status)
        assertEquals("Client no-show", cancelled.cancellationReason)
    }

    @Test
    fun `should delete appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.delete(created.id) }

        then()
        assertTrue(suspendTransaction { fixture.sut.getAll(fixture.businessId) }.isEmpty())
    }

    @Test
    fun `should retrieve appointments for date range`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val baseDate = Instant.fromEpochMilliseconds(1_000_000_000_000L)
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = baseDate)) }

        whenn()
        val range = baseDate..(baseDate + 1.hours)
        val found = suspendTransaction { fixture.sut.getAllForDate(fixture.businessId, range, employeeId = null) }

        then()
        assertEquals(1, found.size)
    }

    @Test
    fun `should retrieve only appointments of given employee for date range`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val baseDate = Instant.fromEpochMilliseconds(1_000_000_000_000L)
        val employee = EmployeeSnapshot.stub()
        val employeeAppointment =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = baseDate, employee = employee)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = baseDate + 30.minutes)) }

        whenn()
        val range = baseDate..(baseDate + 2.hours)
        val found =
            suspendTransaction { fixture.sut.getAllForDate(fixture.businessId, range, employeeId = employee.id) }

        then()
        assertEquals(listOf(employeeAppointment.id), found.map { it.id })
    }

    @Test
    fun `should return every appointment on one page with no next cursor when they fit the limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val page =
            suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(),
                    StartBounds.OPEN,
                    pageRequest(limit = 3),
                )
            }

        then()
        assertEquals(3, page.items.size)
        assertNull(page.next)
    }

    @Test
    fun `should filter paginated appointments by client name query`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        // ClientSnapshot.stub() uses fullName "Client Name"
        val pagination =
            suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(query = "client name"),
                    StartBounds.OPEN,
                    pageRequest(),
                )
            }

        then()
        assertEquals(2, pagination.items.size)
    }

    @Test
    fun `should filter paginated appointments by service name query`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        // ServiceSnapshot.stub() uses name "Service Name"
        val pagination =
            suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(query = "service"),
                    StartBounds.OPEN,
                    pageRequest(),
                )
            }

        then()
        assertEquals(1, pagination.items.size)
    }

    @Test
    fun `should keep paginated query results within the requested business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)
        val own = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction {
            fixture.sut.create(
                AppointmentRequest.stub(businessId = otherBusinessId, date = Instant.fromEpochMilliseconds(0)),
            )
        }

        whenn()
        val byService =
            suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(query = "service"),
                    StartBounds.OPEN,
                    pageRequest(),
                )
            }
        val byClient =
            suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(query = "client name"),
                    StartBounds.OPEN,
                    pageRequest(),
                )
            }

        then()
        assertEquals(listOf(own.id), byService.items.map { it.id })
        assertEquals(listOf(own.id), byClient.items.map { it.id })
    }

    @Test
    fun `should return empty list when paginated query matches nothing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val pagination =
            suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(query = "xyz-nonexistent"),
                    StartBounds.OPEN,
                    pageRequest(),
                )
            }

        then()
        assertTrue(pagination.items.isEmpty())
        assertNull(pagination.next)
    }

    @Test
    fun `should continue the history newest first after the cursor`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val appointments = (0 until 3).map { hour ->
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochSeconds(hour * 3600L)))
            }
        }
        val first =
            suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(),
                    StartBounds.OPEN,
                    pageRequest(limit = 2),
                )
            }

        whenn()
        val second = suspendTransaction {
            fixture.sut.getHistoryPage(
                fixture.businessId,
                AppointmentHistoryFilter(),
                StartBounds.OPEN,
                pageRequest(limit = 2, after = first.next),
            )
        }

        then()
        assertEquals(listOf(appointments[2].id, appointments[1].id), first.items.map { it.id })
        assertEquals(listOf(appointments[0].id), second.items.map { it.id })
        assertNull(second.next)
    }

    @Test
    fun `should page appointments starting at the same time without gaps or repeats`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = (0 until 5).map { suspendTransaction { fixture.sut.create(fixture.buildRequest()) } }

        whenn()
        val pages = mutableListOf<List<Uuid>>()
        var after: PageCursor? = null
        do {
            val page = suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(),
                    StartBounds.OPEN,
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
    fun `should apply the query filter on the pages after the cursor`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val matches = (0 until 3).map { hour ->
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochSeconds(hour * 3600L)))
            }
        }
        val first =
            suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(query = "service"),
                    StartBounds.OPEN,
                    pageRequest(limit = 2),
                )
            }

        whenn()
        val second = suspendTransaction {
            fixture.sut.getHistoryPage(
                fixture.businessId,
                AppointmentHistoryFilter(query = "service"),
                StartBounds.OPEN,
                pageRequest(limit = 2, after = first.next),
            )
        }

        then()
        assertEquals(listOf(matches[0].id), second.items.map { it.id })
        assertNull(second.next)
    }

    @Test
    fun `should mark past scheduled appointments as completed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        // date at epoch → dateEnd = epoch + 30 min, well before now
        val created =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochMilliseconds(0))) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        val updated = suspendTransaction { fixture.sut.getAll(fixture.businessId) }
        assertEquals(AppointmentStatus.COMPLETED, updated.first { it.id == created.id }.status)
    }

    @Test
    fun `should record the system as the completer of automatically completed appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        assertEquals(AppointmentCompletedBy.SYSTEM, suspendTransaction { fixture.sut.get(created.id) }.completedBy)
    }

    @Test
    fun `should not complete past appointments when the business disabled automatic completion`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(automaticCompletion = false)
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.SCHEDULED, found.status)
        assertNull(found.completedBy)
    }

    @Test
    fun `should only mark appointments of businesses with automatic completion enabled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(automaticCompletion = true)
        val disabledBusinessId = fixture.attachBusiness(automaticCompletion = false)
        val enabledAppointment = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val disabledAppointment = suspendTransaction {
            fixture.sut.create(
                AppointmentRequest.stub(businessId = disabledBusinessId, date = Instant.fromEpochMilliseconds(0)),
            )
        }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        assertEquals(AppointmentStatus.COMPLETED, suspendTransaction { fixture.sut.get(enabledAppointment.id) }.status)
        assertEquals(AppointmentStatus.SCHEDULED, suspendTransaction { fixture.sut.get(disabledAppointment.id) }.status)
    }

    @Test
    fun `should not create appointments as completed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        then()
        assertNull(suspendTransaction { fixture.sut.get(created.id) }.completedBy)
    }

    @Test
    fun `should mark appointment as completed by user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(automaticCompletion = false)
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val completed = suspendTransaction { fixture.sut.markCompletedByUser(created.id) }

        then()
        assertEquals(AppointmentStatus.COMPLETED, completed.status)
        assertEquals(AppointmentCompletedBy.USER, completed.completedBy)
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.COMPLETED, found.status)
        assertEquals(AppointmentCompletedBy.USER, found.completedBy)
    }

    @Test
    fun `should throw not found when user completes missing appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.markCompletedByUser(Uuid.random()) } }

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should not complete appointments ending exactly at the cutoff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(created.dateEnd) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.SCHEDULED, found.status)
        assertNull(found.completedBy)
    }

    @Test
    fun `should not mark future appointments as completed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val futureDate = Clock.System.now() + 24.hours
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest(date = futureDate)) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        val all = suspendTransaction { fixture.sut.getAll(fixture.businessId) }
        assertEquals(AppointmentStatus.SCHEDULED, all.first { it.id == created.id }.status)
    }

    @Test
    fun `should not mark no-show appointments as completed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markNoShow(created.id) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        assertEquals(AppointmentStatus.NO_SHOW, suspendTransaction { fixture.sut.get(created.id) }.status)
    }

    @Test
    fun `should mark appointment as no-show`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val marked = suspendTransaction { fixture.sut.markNoShow(created.id) }

        then()
        assertEquals(AppointmentStatus.NO_SHOW, marked.status)
        assertEquals(AppointmentStatus.NO_SHOW, suspendTransaction { fixture.sut.get(created.id) }.status)
    }

    @Test
    fun `should clear the completer when marking completed appointment as no-show`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        whenn()
        val marked = suspendTransaction { fixture.sut.markNoShow(created.id) }

        then()
        assertEquals(AppointmentStatus.NO_SHOW, marked.status)
        assertNull(marked.completedBy)
    }

    @Test
    fun `should throw not found when marking missing appointment as no-show`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.markNoShow(Uuid.random()) } }

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should keep the client's user id on an appointment created from a request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val request = fixture.buildRequest().let { it.copy(client = it.client.copy(userId = clientUserId)) }

        whenn()
        val created = suspendTransaction { fixture.sut.create(request) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals(clientUserId, found.client.userId)
    }

    @Test
    fun `should keep no client user id for a client without an account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val appointment = Appointment.stub(businessId = fixture.businessId)
            .let { it.copy(client = it.client.copy(userId = null)) }

        whenn()
        val created = suspendTransaction { fixture.sut.create(appointment) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertNull(found.client.userId)
    }

    @Test
    fun `should clear the client's user id when anonymizing the client's account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val request = fixture.buildRequest().let { it.copy(client = it.client.copy(userId = clientUserId)) }
        val created = suspendTransaction { fixture.sut.create(request) }

        whenn()
        suspendTransaction { fixture.sut.anonymizeClientUser(clientUserId) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertNull(found.client.userId)
    }

    @Test
    fun `should anonymize client PII on appointments of the deleted client's account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val request = fixture.buildRequest().let {
            it.copy(
                client = it.client.copy(
                    userId = clientUserId,
                    fullName = "Alice",
                    phone = "+123",
                    email = "alice@test.com",
                ),
            )
        }
        val created = suspendTransaction { fixture.sut.create(request) }

        whenn()
        suspendTransaction { fixture.sut.anonymizeClientUser(clientUserId) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals("", found.client.fullName)
        assertTrue(found.client.erased)
        assertNull(found.client.phone)
        assertNull(found.client.email)
        assertEquals(created.client.id, found.client.id)
    }

    @Test
    fun `should give the client ids of the account's appointments only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val own = suspendTransaction {
            fixture.sut.create(fixture.buildRequest().let { it.copy(client = it.client.copy(userId = clientUserId)) })
        }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val clientIds = suspendTransaction { fixture.sut.getClientIdsOfUserForUpdate(clientUserId) }

        then()
        assertEquals(setOf(own.client.id), clientIds)
    }

    @Test
    fun `should keep client PII on appointments of other clients when anonymizing a client's account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val request = fixture.buildRequest().let {
            it.copy(client = it.client.copy(fullName = "Carol", phone = "+456", email = "carol@test.com"))
        }
        val untouched = suspendTransaction { fixture.sut.create(request) }

        whenn()
        suspendTransaction { fixture.sut.anonymizeClientUser(Uuid.random()) }
        val found = suspendTransaction { fixture.sut.get(untouched.id) }

        then()
        assertEquals("Carol", found.client.fullName)
        assertEquals("+456", found.client.phone)
        assertEquals("carol@test.com", found.client.email)
    }

    @Test
    fun `should find the client's scheduled appointments that start after the given time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val request = fixture.buildRequest(date = now + 24.hours).let {
            it.copy(client = it.client.copy(userId = clientUserId))
        }
        val upcoming = suspendTransaction { fixture.sut.create(request) }

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingIdsOfUserForUpdate(clientUserId, now) }

        then()
        assertEquals(listOf(upcoming.id), found)
    }

    @Test
    fun `should not find the user's appointments that started before the given time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val request = fixture.buildRequest(date = now - 24.hours).let {
            it.copy(client = it.client.copy(userId = clientUserId))
        }
        suspendTransaction { fixture.sut.create(request) }

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingIdsOfUserForUpdate(clientUserId, now) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should not find the user's upcoming appointments that are no longer scheduled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val request = fixture.buildRequest(date = now + 24.hours).let {
            it.copy(client = it.client.copy(userId = clientUserId))
        }
        val created = suspendTransaction { fixture.sut.create(request) }
        suspendTransaction { fixture.sut.cancel(created.id, "Business closed") }

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingIdsOfUserForUpdate(clientUserId, now) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should not find upcoming appointments of other users`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours)) }

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingIdsOfUserForUpdate(Uuid.random(), now) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should find the employee's scheduled appointments that start after the given time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employeeUserId = Uuid.random()
        val now = Clock.System.now()
        val upcoming = suspendTransaction {
            fixture.sut.create(
                fixture.buildRequest(date = now + 24.hours, employee = EmployeeSnapshot.stub(userId = employeeUserId)),
            )
        }
        suspendTransaction {
            fixture.sut.create(
                fixture.buildRequest(date = now - 24.hours, employee = EmployeeSnapshot.stub(userId = employeeUserId)),
            )
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingIdsOfUserForUpdate(employeeUserId, now) }

        then()
        assertEquals(listOf(upcoming.id), found)
    }

    @Test
    fun `should load the given appointments with their services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val first = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val second = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val found = suspendTransaction { fixture.sut.getAllByIds(listOf(first.id, second.id)) }

        then()
        assertEquals(setOf(first, second), found.toSet())
    }

    @Test
    fun `should cancel the given appointments with the reason and keep the others`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val cancelled = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val kept = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.cancelAll(listOf(cancelled.id), "User deleted their account") }

        then()
        val found = suspendTransaction { fixture.sut.get(cancelled.id) }
        assertEquals(AppointmentStatus.CANCELLED, found.status)
        assertEquals("User deleted their account", found.cancellationReason)
        assertEquals(AppointmentStatus.SCHEDULED, suspendTransaction { fixture.sut.get(kept.id) }.status)
    }

    @Test
    fun `should return the status change of each appointment cancelled in bulk`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val scheduled = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val noShow = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markNoShow(noShow.id) }

        whenn()
        val changes = suspendTransaction { fixture.sut.cancelAll(listOf(scheduled.id, noShow.id), "reason") }

        then()
        val expected = setOf(
            AppointmentStatusChange(
                fixture.businessId,
                scheduled.client.id,
                AppointmentStatus.SCHEDULED,
                AppointmentStatus.CANCELLED,
            ),
            AppointmentStatusChange(
                fixture.businessId,
                noShow.client.id,
                AppointmentStatus.NO_SHOW,
                AppointmentStatus.CANCELLED,
            ),
        )
        assertEquals(expected, changes.toSet())
    }

    @Test
    fun `should return no status changes when no appointment is cancelled in bulk`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val changes = suspendTransaction { fixture.sut.cancelAll(emptyList(), "reason") }

        then()
        assertEquals(emptyList<AppointmentStatusChange>(), changes)
    }

    @Test
    fun `should unlink the deleted user's account from appointments they booked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest(userId = userId)) }

        whenn()
        suspendTransaction { fixture.sut.unlinkInitiator(userId) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals(Uuid.NIL, found.initiatorUserId)
    }

    @Test
    fun `should keep the initiator of appointments other users booked when unlinking an initiator`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val untouched = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.unlinkInitiator(Uuid.random()) }
        val found = suspendTransaction { fixture.sut.get(untouched.id) }

        then()
        assertEquals(untouched.initiatorUserId, found.initiatorUserId)
    }

    @Test
    fun `should attach price adjustment with additional services to appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val adjustment = PriceAdjustment.stub(
            additionalServices = listOf(
                AdditionalService.stub(
                    service = ServiceSnapshot.stub(price = Money.parse("USD 12.50"), groupName = "Nails"),
                    count = 3,
                ),
            ),
            price = Money.parse("USD 99.99"),
            reason = "Extra wash",
        )

        whenn()
        val adjusted = suspendTransaction { fixture.sut.adjustPrice(created.id, adjustment) }

        then()
        assertEquals(adjustment, adjusted.priceAdjustment)
        assertEquals(adjustment, suspendTransaction { fixture.sut.get(created.id) }.priceAdjustment)
    }

    @Test
    fun `should store an additional service added several times as one row with its count`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val adjustment = PriceAdjustment.stub(additionalServices = listOf(AdditionalService.stub(count = 50)))

        whenn()
        suspendTransaction { fixture.sut.adjustPrice(created.id, adjustment) }

        then()
        assertEquals(1L, suspendTransaction { PriceAdjustmentServicesTable.selectAll().count() })
        assertEquals(adjustment, suspendTransaction { fixture.sut.get(created.id) }.priceAdjustment)
    }

    @Test
    fun `should store price adjustment without reason and additional services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val adjustment = PriceAdjustment.stub(additionalServices = emptyList(), reason = null)

        whenn()
        suspendTransaction { fixture.sut.adjustPrice(created.id, adjustment) }

        then()
        assertEquals(adjustment, suspendTransaction { fixture.sut.get(created.id) }.priceAdjustment)
    }

    @Test
    fun `should replace previous price adjustment of appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction {
            fixture.sut.adjustPrice(
                created.id,
                PriceAdjustment.stub(additionalServices = listOf(AdditionalService.stub(), AdditionalService.stub())),
            )
        }
        val replacement = PriceAdjustment.stub(price = Money.parse("USD 10"), reason = "Corrected")

        whenn()
        val adjusted = suspendTransaction { fixture.sut.adjustPrice(created.id, replacement) }

        then()
        assertEquals(replacement, adjusted.priceAdjustment)
        assertEquals(replacement, suspendTransaction { fixture.sut.get(created.id) }.priceAdjustment)
    }

    @Test
    fun `should return price adjustment when completing and adjusting in the same transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val adjustment = PriceAdjustment.stub()

        whenn()
        val adjusted = suspendTransaction {
            fixture.sut.markCompletedByUser(created.id)
            fixture.sut.adjustPrice(created.id, adjustment)
        }

        then()
        assertEquals(AppointmentStatus.COMPLETED, adjusted.status)
        assertEquals(adjustment, adjusted.priceAdjustment)
    }

    @Test
    fun `should not attach price adjustment to appointment on creation`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        then()
        assertNull(suspendTransaction { fixture.sut.get(created.id) }.priceAdjustment)
    }

    @Test
    fun `should fail to adjust price of missing appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result =
            runCatching { suspendTransaction { fixture.sut.adjustPrice(Uuid.random(), PriceAdjustment.stub()) } }

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should include price adjustments in paginated appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val adjustedAppointment = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val plainAppointment = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val adjustment = PriceAdjustment.stub()
        suspendTransaction { fixture.sut.adjustPrice(adjustedAppointment.id, adjustment) }

        whenn()
        val pagination =
            suspendTransaction {
                fixture.sut.getHistoryPage(
                    fixture.businessId,
                    AppointmentHistoryFilter(),
                    StartBounds.OPEN,
                    pageRequest(),
                )
            }

        then()
        assertEquals(adjustment, pagination.items.first { it.id == adjustedAppointment.id }.priceAdjustment)
        assertNull(pagination.items.first { it.id == plainAppointment.id }.priceAdjustment)
    }

    @Test
    fun `should delete appointment together with its price adjustment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.adjustPrice(created.id, PriceAdjustment.stub()) }

        whenn()
        suspendTransaction { fixture.sut.delete(created.id) }

        then()
        val result = runCatching { suspendTransaction { fixture.sut.get(created.id) } }
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should load all appointments with a constant number of queries`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val singleBusinessId = fixture.attachBusiness(automaticCompletion = true)
        val severalBusinessId = fixture.attachBusiness(automaticCompletion = true)
        seedAdjustedAppointments(fixture, singleBusinessId, count = 1)
        seedAdjustedAppointments(fixture, severalBusinessId, count = 3)

        whenn()
        val singleQueries = countStatements { fixture.sut.getAll(singleBusinessId) }
        val severalQueries = countStatements { fixture.sut.getAll(severalBusinessId) }

        then()
        assertEquals(singleQueries, severalQueries)
    }

    @Test
    fun `should load appointments for a date with a constant number of queries`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val singleBusinessId = fixture.attachBusiness(automaticCompletion = true)
        val severalBusinessId = fixture.attachBusiness(automaticCompletion = true)
        seedAdjustedAppointments(fixture, singleBusinessId, count = 1)
        seedAdjustedAppointments(fixture, severalBusinessId, count = 3)
        val range = Instant.fromEpochMilliseconds(0)..(Instant.fromEpochMilliseconds(0) + 1.hours)

        whenn()
        val singleQueries = countStatements { fixture.sut.getAllForDate(singleBusinessId, range, employeeId = null) }
        val severalQueries = countStatements { fixture.sut.getAllForDate(severalBusinessId, range, employeeId = null) }

        then()
        assertEquals(singleQueries, severalQueries)
    }

    @Test
    fun `should load paginated appointments with a constant number of queries`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val singleBusinessId = fixture.attachBusiness(automaticCompletion = true)
        val severalBusinessId = fixture.attachBusiness(automaticCompletion = true)
        seedAdjustedAppointments(fixture, singleBusinessId, count = 1)
        seedAdjustedAppointments(fixture, severalBusinessId, count = 3)

        whenn()
        val singleQueries =
            countStatements {
                fixture.sut.getHistoryPage(
                    singleBusinessId,
                    AppointmentHistoryFilter(),
                    StartBounds.OPEN,
                    pageRequest(),
                )
            }
        val severalQueries =
            countStatements {
                fixture.sut.getHistoryPage(
                    severalBusinessId,
                    AppointmentHistoryFilter(),
                    StartBounds.OPEN,
                    pageRequest(),
                )
            }

        then()
        assertEquals(singleQueries, severalQueries)
    }

    private suspend fun seedAdjustedAppointments(fixture: SutFixture, businessId: Uuid, count: Int) = repeat(count) {
        val created = suspendTransaction {
            fixture.sut.create(
                AppointmentRequest.stub(businessId = businessId, date = Instant.fromEpochMilliseconds(0)),
            )
        }
        suspendTransaction { fixture.sut.adjustPrice(created.id, PriceAdjustment.stub()) }
    }

    private suspend fun countStatements(read: suspend () -> Unit): Int = suspendTransaction {
        val before = statementCount
        read()
        statementCount - before
    }

    @Test
    fun `should give the client's appointments in the business the linked account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        val appointment = Appointment.stub(businessId = fixture.businessId)
            .let { it.copy(client = it.client.copy(id = clientId, userId = null)) }
        val created = suspendTransaction { fixture.sut.create(appointment) }

        whenn()
        suspendTransaction { fixture.sut.linkClientUser(fixture.businessId, clientId, userId) }

        then()
        assertEquals(userId, suspendTransaction { fixture.sut.get(created.id) }.client.userId)
    }

    @Test
    fun `should leave other clients and other businesses alone when linking an account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)
        val clientId = Uuid.random()
        val appointment = Appointment.stub(businessId = fixture.businessId)
        val otherClient =
            suspendTransaction { fixture.sut.create(appointment.copy(client = appointment.client.copy(userId = null))) }
        val otherBusiness = suspendTransaction {
            fixture.sut.create(
                appointment.copy(
                    id = Uuid.random(),
                    businessId = otherBusinessId,
                    client = appointment.client.copy(id = clientId, userId = null),
                ),
            )
        }

        whenn()
        suspendTransaction { fixture.sut.linkClientUser(fixture.businessId, clientId, Uuid.random()) }

        then()
        assertNull(suspendTransaction { fixture.sut.get(otherClient.id) }.client.userId)
        assertNull(suspendTransaction { fixture.sut.get(otherBusiness.id) }.client.userId)
    }

    @Test
    fun `should move the merged client's appointments in the business to the remaining client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)
        val fromClientId = Uuid.random()
        val toClientId = Uuid.random()
        val request = fixture.buildRequest()
        val merged =
            suspendTransaction { fixture.sut.create(request.copy(client = request.client.copy(id = fromClientId))) }
        val unrelated = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val otherBusiness = suspendTransaction {
            fixture.sut.create(
                request.copy(
                    id = Uuid.random(),
                    businessId = otherBusinessId,
                    client = request.client.copy(id = fromClientId),
                ),
            )
        }

        whenn()
        suspendTransaction { fixture.sut.reassignClients(fixture.businessId, listOf(fromClientId), toClientId) }

        then()
        assertEquals(toClientId, suspendTransaction { fixture.sut.get(merged.id) }.client.id)
        assertEquals(unrelated.client.id, suspendTransaction { fixture.sut.get(unrelated.id) }.client.id)
        assertEquals(fromClientId, suspendTransaction { fixture.sut.get(otherBusiness.id) }.client.id)
    }

    @Test
    fun `should find the deleted client's scheduled appointments that start after the given time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val upcoming = suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours)) }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getUpcomingIdsOfClientForUpdate(fixture.businessId, upcoming.client.id, now)
        }

        then()
        assertEquals(listOf(upcoming.id), found)
    }

    @Test
    fun `should not find the deleted client's appointments that started before the given time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val past = suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now - 24.hours)) }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getUpcomingIdsOfClientForUpdate(fixture.businessId, past.client.id, now)
        }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should not find the deleted client's upcoming appointments that are no longer scheduled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours)) }
        suspendTransaction { fixture.sut.cancel(created.id, "Business closed") }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getUpcomingIdsOfClientForUpdate(fixture.businessId, created.client.id, now)
        }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should not find upcoming appointments of other clients or of another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val deleted = suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 48.hours)) }
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)
        suspendTransaction {
            fixture.sut.create(
                fixture.buildRequest(date = now + 24.hours)
                    .let { it.copy(businessId = otherBusinessId, client = it.client.copy(id = deleted.client.id)) },
            )
        }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getUpcomingIdsOfClientForUpdate(fixture.businessId, deleted.client.id, now)
        }

        then()
        assertEquals(listOf(deleted.id), found)
    }

    @Test
    fun `should load nothing for no appointment ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val found = suspendTransaction { fixture.sut.getAllByIds(emptyList()) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should move appointments of every merged client in the business to the remaining client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val toClientId = Uuid.random()
        val first = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val second = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction {
            fixture.sut.reassignClients(fixture.businessId, listOf(first.client.id, second.client.id), toClientId)
        }

        then()
        assertEquals(toClientId, suspendTransaction { fixture.sut.get(first.id) }.client.id)
        assertEquals(toClientId, suspendTransaction { fixture.sut.get(second.id) }.client.id)
    }

    @Test
    fun `should anonymize the deleted client on all their appointments and unlink their account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val request = fixture.buildRequest().let {
            it.copy(
                client = it.client.copy(
                    userId = Uuid.random(),
                    fullName = "Alice",
                    phone = "+123",
                    email = "alice@test.com",
                ),
            )
        }
        val created = suspendTransaction { fixture.sut.create(request) }

        whenn()
        suspendTransaction { fixture.sut.anonymizeClient(fixture.businessId, created.client.id) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals("", found.client.fullName)
        assertTrue(found.client.erased)
        assertNull(found.client.phone)
        assertNull(found.client.email)
        assertNull(found.client.userId)
        assertEquals(created.client.id, found.client.id)
    }

    @Test
    fun `should keep other clients and other businesses when anonymizing a deleted client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val deleted = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val otherClient = suspendTransaction {
            fixture.sut.create(fixture.buildRequest().let { it.copy(client = it.client.copy(fullName = "Carol")) })
        }
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)
        val otherBusiness = suspendTransaction {
            fixture.sut.create(
                fixture.buildRequest().let {
                    it.copy(
                        businessId = otherBusinessId,
                        client = it.client.copy(id = deleted.client.id, fullName = "Bob"),
                    )
                },
            )
        }

        whenn()
        suspendTransaction { fixture.sut.anonymizeClient(fixture.businessId, deleted.client.id) }

        then()
        assertEquals("Carol", suspendTransaction { fixture.sut.get(otherClient.id) }.client.fullName)
        assertEquals("Bob", suspendTransaction { fixture.sut.get(otherBusiness.id) }.client.fullName)
    }

    @Test
    fun `should keep cancellation and price reasons but clear note and client of a deleted account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val created = suspendTransaction {
            val appointment = fixture.sut.create(
                fixture.buildRequest().let {
                    it.copy(
                        client = it.client.copy(
                            userId = clientUserId,
                            fullName = "Alice",
                            phone = "+123",
                            email = "alice@test.com",
                        ),
                        note = "Allergic to latex",
                    )
                },
            )
            fixture.sut.cancel(appointment.id, "Alice is ill")
            fixture.sut.adjustPrice(appointment.id, PriceAdjustment.stub(reason = "Discount for a regular"))
        }

        whenn()
        suspendTransaction { fixture.sut.anonymizeClientUser(clientUserId) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals("", found.note)
        assertEquals("Alice is ill", found.cancellationReason)
        assertNull(found.client.phone)
        assertNull(found.client.email)
        assertNull(found.client.userId)
        assertEquals("Discount for a regular", found.priceAdjustment?.reason)
    }

    @Test
    fun `should keep cancellation and price reasons but clear note and client of a deleted client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val created = suspendTransaction {
            val appointment = fixture.sut.create(
                fixture.buildRequest().let {
                    it.copy(
                        client = it.client.copy(
                            userId = clientUserId,
                            fullName = "Alice",
                            phone = "+123",
                            email = "alice@test.com",
                        ),
                        note = "Allergic to latex",
                    )
                },
            )
            fixture.sut.cancel(appointment.id, "Alice is ill")
            fixture.sut.adjustPrice(appointment.id, PriceAdjustment.stub(reason = "Discount for a regular"))
        }

        whenn()
        suspendTransaction { fixture.sut.anonymizeClient(fixture.businessId, created.client.id) }
        val found = suspendTransaction { fixture.sut.get(created.id) }

        then()
        assertEquals("", found.note)
        assertEquals("Alice is ill", found.cancellationReason)
        assertNull(found.client.phone)
        assertNull(found.client.email)
        assertNull(found.client.userId)
        assertEquals("Discount for a regular", found.priceAdjustment?.reason)
    }

    @Test
    fun `should keep appointments scheduled until their local end day has passed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(timeZone = TimeZone.of("Europe/Warsaw"))
        val created =
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.parse("2026-11-04T10:00:00Z")))
            }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Instant.parse("2026-11-04T22:59:59Z")) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.SCHEDULED, found.status)
        assertNull(found.completedBy)
    }

    @Test
    fun `should complete appointments at the next local midnight`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(timeZone = TimeZone.of("Europe/Warsaw"))
        val created =
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.parse("2026-11-04T10:00:00Z")))
            }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Instant.parse("2026-11-04T23:00:00Z")) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.COMPLETED, found.status)
        assertEquals(AppointmentCompletedBy.SYSTEM, found.completedBy)
    }

    @Test
    fun `should keep an appointment ending at midnight open for its new local day`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(timeZone = TimeZone.of("Europe/Warsaw"))
        val created =
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.parse("2026-11-04T22:30:00Z")))
            }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Instant.parse("2026-11-04T23:00:00Z")) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.SCHEDULED, found.status)
        assertNull(found.completedBy)
    }

    @Test
    fun `should use the ending day for appointments crossing local midnight`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(timeZone = TimeZone.of("Europe/Warsaw"))
        val created =
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.parse("2026-11-04T22:45:00Z")))
            }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Instant.parse("2026-11-05T12:00:00Z")) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.SCHEDULED, found.status)
        assertNull(found.completedBy)
    }

    @Test
    fun `should wait for midnight in a business west of UTC`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(timeZone = TimeZone.of("America/Los_Angeles"))
        val created =
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.parse("2026-11-04T18:00:00Z")))
            }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Instant.parse("2026-11-05T07:59:59Z")) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.SCHEDULED, found.status)
        assertNull(found.completedBy)
    }

    @Test
    fun `should respect the short local day when daylight saving starts`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(timeZone = TimeZone.of("Europe/Warsaw"))
        val created =
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.parse("2026-03-29T01:00:00Z")))
            }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Instant.parse("2026-03-29T22:00:00Z")) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.COMPLETED, found.status)
        assertEquals(AppointmentCompletedBy.SYSTEM, found.completedBy)
    }

    @Test
    fun `should respect the long local day when daylight saving ends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(timeZone = TimeZone.of("Europe/Warsaw"))
        val created =
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.parse("2026-10-25T01:00:00Z")))
            }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Instant.parse("2026-10-25T22:59:59Z")) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.SCHEDULED, found.status)
        assertNull(found.completedBy)
    }

    @Test
    fun `should complete only businesses whose local end day has passed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val easternBusinessId = fixture.attachBusiness(true, TimeZone.of("Pacific/Kiritimati"))
        val date = Instant.parse("2026-01-01T08:00:00Z")
        val utcAppointment = suspendTransaction { fixture.sut.create(fixture.buildRequest(date = date)) }
        val easternAppointment = suspendTransaction {
            fixture.sut.create(AppointmentRequest.stub(businessId = easternBusinessId, date = date))
        }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Instant.parse("2026-01-01T12:00:00Z")) }

        then()
        assertEquals(AppointmentStatus.SCHEDULED, suspendTransaction { fixture.sut.get(utcAppointment.id) }.status)
        assertEquals(AppointmentStatus.COMPLETED, suspendTransaction { fixture.sut.get(easternAppointment.id) }.status)
    }

    @Test
    fun `should mark expired scheduled appointments unresolved regardless of automatic completion`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val disabledBusinessId = fixture.attachBusiness(false)
        val enabled = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val disabled =
            suspendTransaction { fixture.sut.create(AppointmentRequest.stub(businessId = disabledBusinessId)) }

        whenn()
        suspendTransaction { fixture.sut.markUnresolved(enabled.dateEnd + 1.minutes) }

        then()
        for (id in listOf(enabled.id, disabled.id)) {
            val found = suspendTransaction { fixture.sut.get(id) }
            assertEquals(AppointmentStatus.UNRESOLVED, found.status)
            assertNull(found.completedBy)
        }
        assertEquals(
            AppointmentStatus.UNRESOLVED,
            suspendTransaction {
                fixture.sut.getAll(fixture.businessId)
            }.single().status,
        )
    }

    @Test
    fun `should leave the unresolved cutoff editable and expire it only after the boundary`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(automaticCompletion = false)
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.markUnresolved(created.dateEnd) }
        val atBoundary = suspendTransaction { fixture.sut.get(created.id) }
        suspendTransaction { fixture.sut.markUnresolved(created.dateEnd + 1.minutes) }
        suspendTransaction { fixture.sut.markUnresolved(created.dateEnd + 1.minutes) }

        then()
        assertEquals(AppointmentStatus.SCHEDULED, atBoundary.status)
        val expired = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.UNRESOLVED, expired.status)
        assertNull(expired.completedBy)
    }

    @Test
    fun `should preserve recorded outcomes when expiring scheduled appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val completed = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val cancelled = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val noShow = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction {
            fixture.sut.markCompletedByUser(completed.id)
            fixture.sut.cancel(cancelled.id, "Cancelled")
            fixture.sut.markNoShow(noShow.id)
        }

        whenn()
        suspendTransaction { fixture.sut.markUnresolved(Clock.System.now()) }
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        val confirmed = suspendTransaction { fixture.sut.get(completed.id) }
        assertEquals(AppointmentStatus.COMPLETED, confirmed.status)
        assertEquals(AppointmentCompletedBy.USER, confirmed.completedBy)
        assertEquals(AppointmentStatus.CANCELLED, suspendTransaction { fixture.sut.get(cancelled.id) }.status)
        assertEquals(AppointmentStatus.NO_SHOW, suspendTransaction { fixture.sut.get(noShow.id) }.status)
    }

    @Test
    fun `should preserve unresolved appointments when automatic completion runs`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markUnresolved(Clock.System.now()) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.UNRESOLVED, found.status)
        assertNull(found.completedBy)
    }

    @Test
    fun `should clear completion attribution when cancelling a completed appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        whenn()
        val cancelled = suspendTransaction { fixture.sut.cancel(created.id, "Corrected") }

        then()
        assertEquals(AppointmentStatus.CANCELLED, cancelled.status)
        assertNull(cancelled.completedBy)
        assertNull(suspendTransaction { fixture.sut.get(created.id) }.completedBy)
    }

    @Test
    fun `should reopen a system completed appointment when rescheduled and clear its old checkout`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction {
            fixture.sut.markCompleted(Clock.System.now())
            fixture.sut.adjustPrice(created.id, PriceAdjustment.stub())
        }
        val completed = suspendTransaction { fixture.sut.get(created.id) }
        val rescheduled = completed.copy(
            date = Clock.System.now() + 24.hours,
            status = AppointmentStatus.SCHEDULED,
            completedBy = null,
            priceAdjustment = null,
            resolvedAt = null,
        )

        whenn()
        val updated = suspendTransaction {
            fixture.sut.getForUpdate(created.id)
            fixture.sut.reopen(created.id)
            fixture.sut.update(rescheduled)
        }

        then()
        assertEquals(rescheduled, updated)
        assertEquals(rescheduled, suspendTransaction { fixture.sut.get(created.id) })
    }

    @Test
    fun `should keep the recorded outcome and checkout when the date changes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val recorded = suspendTransaction {
            fixture.sut.markCompletedByUser(created.id)
            fixture.sut.adjustPrice(created.id, PriceAdjustment.stub())
        }
        val moved = recorded.copy(date = Clock.System.now() + 24.hours)

        whenn()
        val updated =
            suspendTransaction {
                fixture.sut.update(
                    moved.copy(status = AppointmentStatus.SCHEDULED, completedBy = null, priceAdjustment = null),
                )
            }

        then()
        assertEquals(moved, updated)
        assertEquals(moved, suspendTransaction { fixture.sut.get(created.id) })
    }

    @Test
    fun `should reopen a recorded appointment and clear its checkout`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val recorded = suspendTransaction {
            fixture.sut.markCompletedByUser(created.id)
            fixture.sut.adjustPrice(created.id, PriceAdjustment.stub())
        }

        whenn()
        suspendTransaction { fixture.sut.reopen(created.id) }

        then()
        assertEquals(
            recorded.copy(
                status = AppointmentStatus.SCHEDULED,
                completedBy = null,
                priceAdjustment = null,
                resolvedAt = null,
            ),
            suspendTransaction { fixture.sut.get(created.id) },
        )
    }

    @Test
    fun `should fail to reopen a missing appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result = runCatching { suspendTransaction { fixture.sut.reopen(Uuid.random()) } }

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should preserve a completed outcome and checkout when only its note changes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val recorded = suspendTransaction {
            fixture.sut.markCompletedByUser(created.id)
            fixture.sut.adjustPrice(created.id, PriceAdjustment.stub())
        }

        whenn()
        val updated = suspendTransaction { fixture.sut.update(recorded.copy(note = "Corrected note")) }

        then()
        assertEquals(recorded.copy(note = "Corrected note"), updated)
        assertEquals(updated, suspendTransaction { fixture.sut.get(created.id) })
    }

    @Test
    fun `should preserve a no-show outcome and checkout when only its note changes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val recorded = suspendTransaction {
            fixture.sut.markNoShow(created.id)
            fixture.sut.adjustPrice(created.id, PriceAdjustment.stub())
        }

        whenn()
        val updated = suspendTransaction { fixture.sut.update(recorded.copy(note = "Corrected note")) }

        then()
        assertEquals(recorded.copy(note = "Corrected note"), updated)
        assertEquals(updated, suspendTransaction { fixture.sut.get(created.id) })
    }

    @Test
    fun `should give the client's nearest scheduled appointments that have not ended, soonest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val latest = fixture.createForClientUser(clientUserId, now + 72.hours)
        val ongoing = fixture.createForClientUser(clientUserId, now - 10.minutes)
        val nearest = fixture.createForClientUser(clientUserId, now + 1.hours, otherBusinessId)

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingOfClientUser(clientUserId, now, limit = 2) }

        then()
        assertEquals(listOf(ongoing.id, nearest.id), found.map { it.id })
        assertFalse(latest.id in found.map { it.id })
    }

    @Test
    fun `should not give the client's ended, cancelled or completed appointments as upcoming`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        fixture.createForClientUser(clientUserId, now - 2.hours)
        val cancelled = fixture.createForClientUser(clientUserId, now + 1.hours)
        val completed = fixture.createForClientUser(clientUserId, now + 2.hours)
        suspendTransaction {
            fixture.sut.cancel(cancelled.id, "Business closed")
            fixture.sut.markCompletedByUser(completed.id)
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingOfClientUser(clientUserId, now, limit = 2) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should not give other clients' appointments or ones the user only booked as upcoming`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val now = Clock.System.now()
        fixture.createForClientUser(Uuid.random(), now + 1.hours)
        val bookedForSomeoneElse = fixture.buildRequest(userId = userId, date = now + 2.hours)
        suspendTransaction {
            fixture.sut.create(
                bookedForSomeoneElse.copy(client = bookedForSomeoneElse.client.copy(userId = Uuid.random())),
            )
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingOfClientUser(userId, now, limit = 2) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should load upcoming appointments with their services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val created = fixture.createForClientUser(clientUserId, now + 1.hours)

        whenn()
        val found = suspendTransaction { fixture.sut.getUpcomingOfClientUser(clientUserId, now, limit = 2) }

        then()
        assertEquals(listOf(created), found)
    }

    @Test
    fun `should give the employee's scheduled appointments overlapping the range, whoever booked them`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val employee = EmployeeSnapshot.stub()
            val start = Instant.parse("2030-06-03T10:00:00Z")
            val first =
                suspendTransaction { fixture.sut.create(fixture.buildRequest(date = start, employee = employee)) }
            val second = suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = start + 1.hours, employee = employee))
            }

            whenn()
            val bookings = suspendTransaction {
                fixture.sut.getEmployeeBookings(fixture.businessId, employee.id, start..<start + 2.hours)
            }

            then()
            assertEquals(
                listOf(
                    BookedRange(first.id, start, start + 30.minutes),
                    BookedRange(second.id, start + 1.hours, start + 90.minutes),
                ),
                bookings.sortedBy { it.start },
            )
        }

    @Test
    fun `should not give appointments only touching the range`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val start = Instant.parse("2030-06-03T10:00:00Z")
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = start, employee = employee)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = start + 2.hours, employee = employee)) }

        whenn()
        val bookings = suspendTransaction {
            fixture.sut.getEmployeeBookings(fixture.businessId, employee.id, start + 30.minutes..<start + 2.hours)
        }

        then()
        assertTrue(bookings.isEmpty())
    }

    @Test
    fun `should not give other employees', other businesses' or inactive appointments as employee bookings`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val employee = EmployeeSnapshot.stub()
            val start = Instant.parse("2030-06-03T10:00:00Z")
            val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = start)) }
            suspendTransaction {
                fixture.sut.create(
                    fixture.buildRequest(date = start, employee = employee).copy(businessId = otherBusinessId),
                )
            }
            val cancelled = suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = start, employee = employee))
            }
            suspendTransaction { fixture.sut.cancel(cancelled.id, "Client called") }

            whenn()
            val bookings = suspendTransaction {
                fixture.sut.getEmployeeBookings(fixture.businessId, employee.id, start..<start + 1.hours)
            }

            then()
            assertTrue(bookings.isEmpty())
        }

    @Test
    fun `should give the scheduled appointments of each request's employee overlapping it, soonest first`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val first = EmployeeSnapshot.stub()
            val second = EmployeeSnapshot.stub()
            val start = Instant.parse("2030-06-03T10:00:00Z")
            val requests = listOf(
                fixture.buildRequest(date = start, employee = first),
                fixture.buildRequest(date = start + 3.hours, employee = second),
            )
            val ofSecond = fixture.schedule(start + 3.hours + 20.minutes, second)
            val ofFirst = fixture.schedule(start + 15.minutes, first)
            fixture.schedule(start + 3.hours, first)
            fixture.schedule(start + 30.minutes, first)
            val cancelled = fixture.schedule(start, first)
            suspendTransaction { fixture.sut.cancel(cancelled.id, "Client called") }
            val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)
            suspendTransaction {
                fixture.sut.create(
                    fixture.buildRequest(date = start, employee = first).copy(businessId = otherBusinessId),
                )
            }

            whenn()
            val blocking = suspendTransaction { fixture.sut.getBlocking(fixture.businessId, requests, Duration.ZERO) }

            then()
            assertEquals(listOf(ofFirst.id, ofSecond.id), blocking.map { it.id })
        }

    @Test
    fun `should give the scheduled appointments within the break around a request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val start = Instant.parse("2030-06-03T10:00:00Z")
        val request = fixture.buildRequest(date = start, employee = employee)
        val before = fixture.schedule(start - 40.minutes, employee)
        fixture.schedule(start - 45.minutes, employee)
        val after = fixture.schedule(start + 40.minutes, employee)
        fixture.schedule(start + 45.minutes, employee)

        whenn()
        val blocking = suspendTransaction { fixture.sut.getBlocking(fixture.businessId, listOf(request), 15.minutes) }

        then()
        assertEquals(listOf(before.id, after.id), blocking.map { it.id })
    }

    @Test
    fun `should load the blocking appointments with their services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val start = Instant.parse("2030-06-03T10:00:00Z")
        val scheduled = fixture.schedule(start, employee)

        whenn()
        val blocking = suspendTransaction {
            fixture.sut.getBlocking(
                fixture.businessId,
                listOf(fixture.buildRequest(date = start, employee = employee)),
                Duration.ZERO,
            )
        }

        then()
        assertEquals(scheduled.services, blocking.single().services)
    }

    @Test
    fun `should give no blocking appointments for no requests`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val start = Instant.parse("2030-06-03T10:00:00Z")
        fixture.schedule(start, EmployeeSnapshot.stub())

        whenn()
        val blocking = suspendTransaction { fixture.sut.getBlocking(fixture.businessId, emptyList(), Duration.ZERO) }

        then()
        assertTrue(blocking.isEmpty())
    }

    private suspend fun SutFixture.history(
        filter: AppointmentHistoryFilter,
        starts: StartBounds = StartBounds.OPEN,
        after: PageCursor? = null,
        limit: Int = 10,
    ): Page<Appointment> {
        return suspendTransaction { sut.getHistoryPage(businessId, filter, starts, pageRequest(limit, after)) }
    }

    @Test
    fun `should filter the history by client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val match = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val page = fixture.history(AppointmentHistoryFilter(clientId = match.client.id))

        then()
        assertEquals(listOf(match.id), page.items.map { it.id })
    }

    @Test
    fun `should filter the history by reference`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val match = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val page = fixture.history(AppointmentHistoryFilter(reference = match.reference))

        then()
        assertEquals(listOf(match.id), page.items.map { it.id })
    }

    @Test
    fun `should filter the history by employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val match = suspendTransaction { fixture.sut.create(fixture.buildRequest(employee = employee)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val page = fixture.history(AppointmentHistoryFilter(employeeId = employee.id))

        then()
        assertEquals(listOf(match.id), page.items.map { it.id })
    }

    @Test
    fun `should filter the history by any of the given statuses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val scheduled = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val cancelled = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.cancel(cancelled.id, "reason") }
        val noShow = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markNoShow(noShow.id) }

        whenn()
        val onlyCancelled = fixture.history(AppointmentHistoryFilter(statuses = setOf(AppointmentStatus.CANCELLED)))
        val cancelledOrScheduled = fixture.history(
            AppointmentHistoryFilter(statuses = setOf(AppointmentStatus.CANCELLED, AppointmentStatus.SCHEDULED)),
        )

        then()
        assertEquals(listOf(cancelled.id), onlyCancelled.items.map { it.id })
        assertEquals(setOf(scheduled.id, cancelled.id), cancelledOrScheduled.items.map { it.id }.toSet())
    }

    @Test
    fun `should keep appointments starting from the first bound and before the second`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val appointments = (0 until 3).map { hour ->
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochSeconds(hour * 3600L)))
            }
        }
        val starts = StartBounds(from = Instant.fromEpochSeconds(3600), until = Instant.fromEpochSeconds(7200))

        whenn()
        val page = fixture.history(AppointmentHistoryFilter(), starts)

        then()
        assertEquals(listOf(appointments[1].id), page.items.map { it.id })
    }

    @Test
    fun `should continue the history soonest first after the cursor when asked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val appointments = (0 until 3).map { hour ->
            suspendTransaction {
                fixture.sut.create(fixture.buildRequest(date = Instant.fromEpochSeconds(hour * 3600L)))
            }
        }
        val filter = AppointmentHistoryFilter(order = HistoryOrder.SOONEST_FIRST)
        val first = fixture.history(filter, limit = 2)

        whenn()
        val second = fixture.history(filter, after = first.next, limit = 2)

        then()
        assertEquals(listOf(appointments[0].id, appointments[1].id), first.items.map { it.id })
        assertEquals(listOf(appointments[2].id), second.items.map { it.id })
        assertNull(second.next)
    }

    @Test
    fun `should page every appointment of the client's account across businesses, newest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val past = fixture.createForClientUser(clientUserId, now - 48.hours)
        val upcoming = fixture.createForClientUser(clientUserId, now + 1.hours, otherBusinessId)
        fixture.createForClientUser(Uuid.random(), now + 2.hours)

        whenn()
        val page = suspendTransaction {
            fixture.sut.getPageOfClientUser(clientUserId, OwnAppointmentFilter(), now, pageRequest(limit = 10))
        }

        then()
        assertEquals(listOf(upcoming.id, past.id), page.items.map { it.id })
        assertNull(page.next)
    }

    @Test
    fun `should page the client's appointments that have not ended, soonest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val later = fixture.createForClientUser(clientUserId, now + 72.hours)
        val ongoing = fixture.createForClientUser(clientUserId, now - 10.minutes)
        fixture.createForClientUser(clientUserId, now - 48.hours)
        val filter = OwnAppointmentFilter(period = BookingPeriod.UPCOMING)

        whenn()
        val page = suspendTransaction {
            fixture.sut.getPageOfClientUser(clientUserId, filter, now, pageRequest(limit = 10))
        }

        then()
        assertEquals(listOf(ongoing.id, later.id), page.items.map { it.id })
    }

    @Test
    fun `should page the client's appointments that have ended, newest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val older = fixture.createForClientUser(clientUserId, now - 72.hours)
        val newer = fixture.createForClientUser(clientUserId, now - 48.hours)
        fixture.createForClientUser(clientUserId, now - 10.minutes)
        fixture.createForClientUser(clientUserId, now + 1.hours)
        val filter = OwnAppointmentFilter(period = BookingPeriod.PAST)

        whenn()
        val page = suspendTransaction {
            fixture.sut.getPageOfClientUser(clientUserId, filter, now, pageRequest(limit = 10))
        }

        then()
        assertEquals(listOf(newer.id, older.id), page.items.map { it.id })
    }

    @Test
    fun `should page only the client's appointments in the given statuses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val scheduled = fixture.createForClientUser(clientUserId, now + 1.hours)
        val cancelled = fixture.createForClientUser(clientUserId, now + 2.hours)
        val completed = fixture.createForClientUser(clientUserId, now + 3.hours)
        suspendTransaction {
            fixture.sut.cancel(cancelled.id, "Business closed")
            fixture.sut.markCompletedByUser(completed.id)
        }
        val filter = OwnAppointmentFilter(statuses = setOf(AppointmentStatus.SCHEDULED, AppointmentStatus.CANCELLED))

        whenn()
        val page = suspendTransaction {
            fixture.sut.getPageOfClientUser(clientUserId, filter, now, pageRequest(limit = 10))
        }

        then()
        assertEquals(listOf(cancelled.id, scheduled.id), page.items.map { it.id })
    }

    @Test
    fun `should continue the client's upcoming appointments after the cursor`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val appointments = (1..3).map { fixture.createForClientUser(clientUserId, now + it.hours) }
        val filter = OwnAppointmentFilter(period = BookingPeriod.UPCOMING)
        val first = suspendTransaction {
            fixture.sut.getPageOfClientUser(clientUserId, filter, now, pageRequest(limit = 2))
        }

        whenn()
        val second = suspendTransaction {
            fixture.sut.getPageOfClientUser(clientUserId, filter, now, pageRequest(limit = 2, after = first.next))
        }

        then()
        assertEquals(listOf(appointments[0].id, appointments[1].id), first.items.map { it.id })
        assertEquals(listOf(appointments[2].id), second.items.map { it.id })
        assertNull(second.next)
    }

    @Test
    fun `should page the client's appointments starting at the same time without gaps or repeats`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val now = Clock.System.now()
        val created = (0 until 5).map { fixture.createForClientUser(clientUserId, now - 48.hours) }

        whenn()
        val pages = mutableListOf<List<Uuid>>()
        var after: PageCursor? = null
        do {
            val page = suspendTransaction {
                fixture.sut.getPageOfClientUser(
                    clientUserId,
                    OwnAppointmentFilter(period = BookingPeriod.PAST),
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
    fun `should load the client's page of appointments with their services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clientUserId = Uuid.random()
        val created = fixture.createForClientUser(clientUserId, Clock.System.now() + 1.hours)

        whenn()
        val page = suspendTransaction {
            fixture.sut.getPageOfClientUser(
                clientUserId,
                OwnAppointmentFilter(),
                Clock.System.now(),
                pageRequest(limit = 10),
            )
        }

        then()
        assertEquals(created.services, page.items.single().services)
    }

    @Test
    fun `should stamp the creation time and no other time on an appointment created by staff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val sent = Appointment.stub(
            businessId = fixture.businessId,
            createdAt = Instant.fromEpochMilliseconds(0),
            requestedAt = Instant.fromEpochMilliseconds(0),
            resolvedAt = Instant.fromEpochMilliseconds(0),
        )
        val before = Clock.System.now()

        whenn()
        val created = suspendTransaction { fixture.sut.create(sent) }

        then()
        val after = Clock.System.now()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertStampedBetween(before, after, created.createdAt)
        assertStampedBetween(before, after, found.createdAt)
        assertNull(found.requestedAt)
        assertNull(found.resolvedAt)
    }

    @Test
    fun `should copy the request's creation time into the request time of an appointment approved from it`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val requestedAt = Instant.parse("2026-12-01T10:15:30.123456Z")
            val request = fixture.buildRequest().copy(createdAt = requestedAt)
            val before = Clock.System.now()

            whenn()
            val created = suspendTransaction { fixture.sut.create(request) }

            then()
            val after = Clock.System.now()
            val found = suspendTransaction { fixture.sut.get(created.id) }
            assertEquals(requestedAt, created.requestedAt)
            assertEquals(requestedAt, found.requestedAt)
            assertStampedBetween(before, after, found.createdAt)
            assertNull(found.resolvedAt)
        }

    @Test
    fun `should keep the creation and request times when rescheduling`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val requestedAt = Instant.parse("2026-12-01T10:15:30.123456Z")
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest().copy(createdAt = requestedAt)) }
        val stored = suspendTransaction { fixture.sut.get(created.id) }
        val moved = stored.copy(
            date = Clock.System.now() + 24.hours,
            createdAt = Instant.fromEpochMilliseconds(0),
            requestedAt = null,
        )

        whenn()
        val updated = suspendTransaction { fixture.sut.update(moved) }

        then()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(stored.createdAt, updated.createdAt)
        assertEquals(stored.createdAt, found.createdAt)
        assertEquals(requestedAt, found.requestedAt)
    }

    @Test
    fun `should stamp the resolution time when cancelling an appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val before = Clock.System.now()

        whenn()
        val cancelled = suspendTransaction { fixture.sut.cancel(created.id, "Client called") }

        then()
        val after = Clock.System.now()
        assertStampedBetween(before, after, cancelled.resolvedAt)
        assertStampedBetween(before, after, suspendTransaction { fixture.sut.get(created.id) }.resolvedAt)
    }

    @Test
    fun `should replace the completion time with the cancellation time when cancelling a completed appointment`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
            suspendTransaction { fixture.sut.markCompletedByUser(created.id) }
            val before = Clock.System.now()

            whenn()
            suspendTransaction { fixture.sut.cancel(created.id, "Entered by mistake") }

            then()
            val after = Clock.System.now()
            assertStampedBetween(before, after, suspendTransaction { fixture.sut.get(created.id) }.resolvedAt)
        }

    @Test
    fun `should stamp the resolution time on appointments cancelled in bulk`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val cancelled = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val kept = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val before = Clock.System.now()

        whenn()
        suspendTransaction { fixture.sut.cancelAll(listOf(cancelled.id), "Business closed") }

        then()
        val after = Clock.System.now()
        assertStampedBetween(before, after, suspendTransaction { fixture.sut.get(cancelled.id) }.resolvedAt)
        assertNull(suspendTransaction { fixture.sut.get(kept.id) }.resolvedAt)
    }

    @Test
    fun `should stamp the resolution time with the given time when completing appointments automatically`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
            val now = Instant.parse("2026-12-01T10:15:30.123456Z")

            whenn()
            suspendTransaction { fixture.sut.markCompleted(now) }

            then()
            assertEquals(now, suspendTransaction { fixture.sut.get(created.id) }.resolvedAt)
        }

    @Test
    fun `should stamp the resolution time when marking appointments unresolved`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup(automaticCompletion = false)
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val before = Clock.System.now()

        whenn()
        suspendTransaction { fixture.sut.markUnresolved(created.dateEnd + 1.minutes) }

        then()
        val after = Clock.System.now()
        val found = suspendTransaction { fixture.sut.get(created.id) }
        assertEquals(AppointmentStatus.UNRESOLVED, found.status)
        assertStampedBetween(before, after, found.resolvedAt)
    }

    @Test
    fun `should stamp the resolution time when a user completes an appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val before = Clock.System.now()

        whenn()
        val completed = suspendTransaction { fixture.sut.markCompletedByUser(created.id) }

        then()
        val after = Clock.System.now()
        assertStampedBetween(before, after, completed.resolvedAt)
        assertStampedBetween(before, after, suspendTransaction { fixture.sut.get(created.id) }.resolvedAt)
    }

    @Test
    fun `should stamp the resolution time when marking an appointment as no-show`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val before = Clock.System.now()

        whenn()
        val marked = suspendTransaction { fixture.sut.markNoShow(created.id) }

        then()
        val after = Clock.System.now()
        assertStampedBetween(before, after, marked.resolvedAt)
        assertStampedBetween(before, after, suspendTransaction { fixture.sut.get(created.id) }.resolvedAt)
    }

    @Test
    fun `should clear the resolution time when reopening an appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markNoShow(created.id) }

        whenn()
        suspendTransaction { fixture.sut.reopen(created.id) }

        then()
        assertNull(suspendTransaction { fixture.sut.get(created.id) }.resolvedAt)
    }

    @Test
    fun `should report that merging moved the merged client's appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val fromClientId = Uuid.random()
        val request = fixture.buildRequest()
        suspendTransaction { fixture.sut.create(request.copy(client = request.client.copy(id = fromClientId))) }

        whenn()
        val moved = suspendTransaction {
            fixture.sut.reassignClients(fixture.businessId, listOf(fromClientId), Uuid.random())
        }

        then()
        assertTrue(moved)
    }

    @Test
    fun `should report that merging moved nothing when the merged clients have no appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        val moved = suspendTransaction {
            fixture.sut.reassignClients(fixture.businessId, listOf(Uuid.random()), Uuid.random())
        }
        val movedNone =
            suspendTransaction { fixture.sut.reassignClients(fixture.businessId, emptyList(), Uuid.random()) }

        then()
        assertFalse(moved)
        assertFalse(movedNone)
    }

    @Test
    fun `should not complete an appointment left without employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val left = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val assigned = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markEmployeeRemoved(listOf(left.id)) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        assertEquals(AppointmentStatus.SCHEDULED, suspendTransaction { fixture.sut.get(left.id) }.status)
        assertEquals(AppointmentStatus.COMPLETED, suspendTransaction { fixture.sut.get(assigned.id) }.status)
    }

    @Test
    fun `should mark an appointment left without employee unresolved once its time is long past`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val left = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markEmployeeRemoved(listOf(left.id)) }

        whenn()
        suspendTransaction { fixture.sut.markUnresolved(left.dateEnd + 1.minutes) }

        then()
        assertEquals(AppointmentStatus.UNRESOLVED, suspendTransaction { fixture.sut.get(left.id) }.status)
    }

    @Test
    fun `should complete an appointment left without employee again once another employee has it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val left = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markEmployeeRemoved(listOf(left.id)) }
        suspendTransaction { fixture.sut.update(left.copy(employee = EmployeeSnapshot.stub())) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        assertEquals(AppointmentStatus.COMPLETED, suspendTransaction { fixture.sut.get(left.id) }.status)
    }

    @Test
    fun `should keep an appointment left without employee when an update keeps its employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val left = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markEmployeeRemoved(listOf(left.id)) }
        suspendTransaction { fixture.sut.update(left.copy(note = "Call the client")) }

        whenn()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }

        then()
        assertEquals(AppointmentStatus.SCHEDULED, suspendTransaction { fixture.sut.get(left.id) }.status)
    }

    @Test
    fun `should mark no appointment left without employee when given no ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }

        whenn()
        suspendTransaction { fixture.sut.markEmployeeRemoved(emptyList()) }

        then()
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }
        assertEquals(AppointmentStatus.COMPLETED, suspendTransaction { fixture.sut.get(created.id) }.status)
    }

    @Test
    fun `should lock the employee's upcoming scheduled appointments in the business, earliest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val employee = EmployeeSnapshot.stub()
        val later =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 48.hours, employee = employee)) }
        val sooner =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now - 24.hours, employee = employee)) }
        val cancelled =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee)) }
        suspendTransaction { fixture.sut.cancel(cancelled.id, "Closed") }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours)) }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getUpcomingIdsOfEmployeeForUpdate(fixture.businessId, employee.id, now)
        }

        then()
        assertEquals(listOf(sooner.id, later.id), found)
    }

    @Test
    fun `should count only the employee's scheduled appointments in the business that start later`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val employee = EmployeeSnapshot.stub()
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 48.hours, employee = employee)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee)) }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now - 24.hours, employee = employee)) }
        val cancelled =
            suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee)) }
        suspendTransaction { fixture.sut.cancel(cancelled.id, "Closed") }
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours)) }

        whenn()
        val count = suspendTransaction { fixture.sut.countUpcomingOfEmployee(fixture.businessId, employee.id, now) }

        then()
        assertEquals(2L, count)
    }

    @Test
    fun `should not count the employee's appointments in another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val employee = EmployeeSnapshot.stub()
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee)) }
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)

        whenn()
        val count = suspendTransaction { fixture.sut.countUpcomingOfEmployee(otherBusinessId, employee.id, now) }

        then()
        assertEquals(0L, count)
    }

    @Test
    fun `should not lock the employee's appointments in another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = Clock.System.now()
        val employee = EmployeeSnapshot.stub()
        suspendTransaction { fixture.sut.create(fixture.buildRequest(date = now + 24.hours, employee = employee)) }
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)

        whenn()
        val found = suspendTransaction {
            fixture.sut.getUpcomingIdsOfEmployeeForUpdate(otherBusinessId, employee.id, now)
        }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should move appointments to another employee and clear the removed employee mark`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val left = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        suspendTransaction { fixture.sut.markEmployeeRemoved(listOf(left.id)) }
        val target = EmployeeSnapshot.stub()

        whenn()
        suspendTransaction { fixture.sut.moveToEmployee(fixture.businessId, listOf(left.id), target) }

        then()
        assertEquals(target, suspendTransaction { fixture.sut.get(left.id) }.employee)
        suspendTransaction { fixture.sut.markCompleted(Clock.System.now()) }
        assertEquals(AppointmentStatus.COMPLETED, suspendTransaction { fixture.sut.get(left.id) }.status)
    }

    @Test
    fun `should not move an appointment of another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.buildRequest()) }
        val otherBusinessId = fixture.attachBusiness(automaticCompletion = true)

        whenn()
        suspendTransaction { fixture.sut.moveToEmployee(otherBusinessId, listOf(created.id), EmployeeSnapshot.stub()) }

        then()
        assertEquals(created.employee, suspendTransaction { fixture.sut.get(created.id) }.employee)
    }

    @Test
    fun `should move nothing when given no ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result = runCatching {
            suspendTransaction { fixture.sut.moveToEmployee(fixture.businessId, emptyList(), EmployeeSnapshot.stub()) }
        }

        then()
        assertTrue(result.isSuccess)
    }
}
