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
import com.bookk.appointments.data.orm.table.SettingsTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.AdditionalService
import com.bookk.appointments.domain.api.entity.AnalyticsAppointment
import com.bookk.appointments.domain.api.entity.AnalyticsClientVisit
import com.bookk.appointments.domain.api.entity.AnalyticsCompletedVisit
import com.bookk.appointments.domain.api.entity.AnalyticsExpiredRequest
import com.bookk.appointments.domain.api.entity.AnalyticsRequest
import com.bookk.appointments.domain.api.entity.AnalyticsServiceLine
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.ClientSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.PriceAdjustment
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentAnalyticsDataSourceImplTest {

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
            AppointmentRequestTable,
            AppointmentRequestServicesTable,
        )
        val sut = AppointmentAnalyticsDataSourceImpl()
        val appointments = AppointmentDataSourceImpl(testSnapshotCipher())
        val requests = AppointmentRequestDataSourceImpl(InMemoryCacheClient(), testSnapshotCipher())
        val businessId: Uuid = Uuid.random()
        val otherBusinessId: Uuid = Uuid.random()
        val dayStart: Instant = Instant.parse("2026-03-10T00:00:00Z")
        val window: OpenEndRange<Instant> = dayStart..<dayStart + 1.days

        suspend fun setup() {
            suspendTransaction {
                listOf(businessId, otherBusinessId).forEach {
                    AppointmentSubscriptionDataSourceImpl().attachBusiness(BusinessSnapshot.stub(id = it))
                    AppointmentSettingsDataSourceImpl().create(AppointmentSettings.stub(it))
                }
            }
        }

        suspend fun appointment(
            date: Instant,
            employee: EmployeeSnapshot = EmployeeSnapshot.stub(),
            services: List<ServiceSnapshot> = listOf(ServiceSnapshot.stub()),
            businessId: Uuid = this.businessId,
            client: ClientSnapshot = ClientSnapshot.stub(),
        ): Appointment = suspendTransaction {
            appointments.create(
                Appointment.stub(businessId = businessId, date = date)
                    .copy(employee = employee, client = client, services = services),
            )
        }

        suspend fun request(
            createdAt: Instant,
            employee: EmployeeSnapshot = EmployeeSnapshot.stub(),
            businessId: Uuid = this.businessId,
        ): AppointmentRequest = suspendTransaction {
            val created = requests.create(AppointmentRequest.stub(businessId = businessId, employee = employee))
            AppointmentRequestTable.update(where = { AppointmentRequestTable.id eq created.id }) {
                it[AppointmentRequestTable.createdAt] = createdAt
            }
            created
        }
    }

    @Test
    fun `should give the appointments of the business starting in the window with their prices and times`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val employee = EmployeeSnapshot.stub()
            val inside = fixture.appointment(
                fixture.dayStart + 9.hours,
                employee = employee,
                services = listOf(ServiceSnapshot.stub(price = Money.parse("USD 10"), duration = 45.minutes)),
            )
            suspendTransaction {
                fixture.appointments.markCompletedByUser(inside.id)
                fixture.appointments.adjustPrice(inside.id, PriceAdjustment.stub(price = Money.parse("USD 12")))
            }
            fixture.appointment(fixture.dayStart - 1.minutes)
            fixture.appointment(fixture.window.endExclusive)
            fixture.appointment(fixture.dayStart + 9.hours, businessId = fixture.otherBusinessId)

            whenn()
            val found = suspendTransaction { fixture.sut.getAppointments(fixture.businessId, null, fixture.window) }

            then()
            val stored = suspendTransaction { fixture.appointments.get(inside.id) }
            assertEquals(
                listOf(
                    AnalyticsAppointment(
                        employeeId = employee.id,
                        start = fixture.dayStart + 9.hours,
                        end = fixture.dayStart + 9.hours + 45.minutes,
                        status = AppointmentStatus.COMPLETED,
                        basePrice = 1000,
                        finalPrice = 1200,
                        createdAt = stored.createdAt,
                        requestedAt = null,
                        resolvedAt = stored.resolvedAt,
                    ),
                ),
                found,
            )
        }

    @Test
    fun `should give only the appointments of the given employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        fixture.appointment(fixture.dayStart, employee = employee)
        fixture.appointment(fixture.dayStart)

        whenn()
        val found = suspendTransaction {
            fixture.sut.getAppointments(fixture.businessId, employee.userId, fixture.window)
        }

        then()
        assertEquals(listOf(employee.id), found.map { it.employeeId })
    }

    @Test
    fun `should give the booked and adjusted services of completed visits only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val repeated = ServiceSnapshot.stub(price = Money.parse("USD 10"))
        val employee = EmployeeSnapshot.stub()
        val completed = fixture.appointment(
            fixture.dayStart,
            employee = employee,
            services = listOf(repeated, repeated),
        )
        val extra = ServiceSnapshot.stub(price = Money.parse("USD 3"))
        suspendTransaction {
            fixture.appointments.markCompletedByUser(completed.id)
            fixture.appointments.adjustPrice(
                completed.id,
                PriceAdjustment.stub(additionalServices = listOf(AdditionalService.stub(service = extra, count = 4))),
            )
        }
        fixture.appointment(fixture.dayStart + 1.hours)

        whenn()
        val visits = suspendTransaction { fixture.sut.getCompletedVisits(fixture.businessId, null, fixture.window) }

        then()
        assertEquals(
            listOf(
                AnalyticsCompletedVisit(
                    employeeId = employee.id,
                    start = fixture.dayStart,
                    booked = listOf(AnalyticsServiceLine(repeated.id, 1000, 2)),
                    adjusted = listOf(AnalyticsServiceLine(extra.id, 300, 4)),
                ),
            ),
            visits,
        )
    }

    @Test
    fun `should give a completed visit without adjustment with no adjusted services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val service = ServiceSnapshot.stub(price = Money.parse("USD 7"))
        val employee = EmployeeSnapshot.stub()
        val completed = fixture.appointment(fixture.dayStart, employee = employee, services = listOf(service))
        suspendTransaction { fixture.appointments.markCompletedByUser(completed.id) }
        val other = fixture.appointment(fixture.dayStart)
        suspendTransaction { fixture.appointments.markCompletedByUser(other.id) }

        whenn()
        val visits = suspendTransaction {
            fixture.sut.getCompletedVisits(fixture.businessId, employee.userId, fixture.window)
        }

        then()
        assertEquals(
            listOf(
                AnalyticsCompletedVisit(
                    employee.id,
                    fixture.dayStart,
                    listOf(AnalyticsServiceLine(service.id, 700, 1)),
                    emptyList(),
                ),
            ),
            visits,
        )
    }

    @Test
    fun `should give no adjusted services for a completed visit adjusted only in price`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val service = ServiceSnapshot.stub(price = Money.parse("USD 7"))
        val employee = EmployeeSnapshot.stub()
        val completed = fixture.appointment(fixture.dayStart, employee = employee, services = listOf(service))
        suspendTransaction {
            fixture.appointments.markCompletedByUser(completed.id)
            fixture.appointments.adjustPrice(
                completed.id,
                PriceAdjustment.stub(price = Money.parse("USD 9"), additionalServices = emptyList()),
            )
        }

        whenn()
        val visits = suspendTransaction { fixture.sut.getCompletedVisits(fixture.businessId, null, fixture.window) }

        then()
        assertEquals(
            listOf(
                AnalyticsCompletedVisit(
                    employeeId = employee.id,
                    start = fixture.dayStart,
                    booked = listOf(AnalyticsServiceLine(service.id, 700, 1)),
                    adjusted = emptyList(),
                ),
            ),
            visits,
        )
    }

    @Test
    fun `should give the requests of the business created in the window`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val inside = fixture.request(fixture.dayStart + 2.hours, employee = employee)
        suspendTransaction { fixture.requests.decline(inside.id, "Busy") }
        fixture.request(fixture.dayStart - 1.minutes)
        fixture.request(fixture.dayStart + 2.hours, businessId = fixture.otherBusinessId)

        whenn()
        val found = suspendTransaction { fixture.sut.getRequests(fixture.businessId, null, fixture.window) }

        then()
        assertEquals(listOf(AnalyticsRequest(employeeId = employee.id, createdAt = fixture.dayStart + 2.hours)), found)
    }

    @Test
    fun `should give only the requests of the given employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        fixture.request(fixture.dayStart, employee = employee)
        fixture.request(fixture.dayStart)

        whenn()
        val found = suspendTransaction { fixture.sut.getRequests(fixture.businessId, employee.userId, fixture.window) }

        then()
        assertEquals(listOf(employee.id), found.map { it.employeeId })
    }

    @Test
    fun `should give only the requests the outdated job cancelled, on the time it cancelled them`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val outdated = fixture.request(fixture.dayStart, employee = employee)
        val withdrawn = fixture.request(fixture.dayStart)
        val declined = fixture.request(fixture.dayStart)
        fixture.request(fixture.dayStart, businessId = fixture.otherBusinessId)
        suspendTransaction {
            fixture.requests.withdraw(withdrawn.id)
            fixture.requests.decline(declined.id, "Busy")
            fixture.requests.cancelOutdated(Clock.System.now())
        }
        val expiredAt = requireNotNull(suspendTransaction { fixture.requests.get(outdated.id) }?.resolvedAt)

        whenn()
        val found = suspendTransaction {
            fixture.sut.getExpiredRequests(fixture.businessId, null, expiredAt - 1.hours..<expiredAt + 1.hours)
        }

        then()
        assertEquals(listOf(AnalyticsExpiredRequest(employeeId = employee.id, expiredAt = expiredAt)), found)
    }

    @Test
    fun `should give only the expired requests cancelled in the window`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        fixture.request(fixture.dayStart)
        val cutoff = Clock.System.now()
        suspendTransaction { fixture.requests.cancelOutdated(cutoff) }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getExpiredRequests(fixture.businessId, null, cutoff - 1.days..<cutoff - 1.hours)
        }

        then()
        assertEquals(emptyList<AnalyticsExpiredRequest>(), found)
    }

    @Test
    fun `should give only the expired requests of the given employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        fixture.request(fixture.dayStart, employee = employee)
        fixture.request(fixture.dayStart)
        val cutoff = Clock.System.now()
        suspendTransaction { fixture.requests.cancelOutdated(cutoff) }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getExpiredRequests(fixture.businessId, employee.userId, cutoff - 1.hours..<cutoff + 1.hours)
        }

        then()
        assertEquals(listOf(employee.id), found.map { it.employeeId })
    }

    @Test
    fun `should give the completed and no-show visits of the business with their client, employee and price`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val employee = EmployeeSnapshot.stub()
            val withAccount = ClientSnapshot.stub(userId = Uuid.random())
            val withoutAccount = ClientSnapshot.stub(userId = null)
            val service = ServiceSnapshot.stub(price = Money.parse("USD 10"))
            val adjusted = fixture.appointment(fixture.dayStart, employee, listOf(service), client = withAccount)
            val noShow = fixture.appointment(
                fixture.dayStart + 2.hours,
                employee,
                listOf(service),
                client = withAccount,
            )
            val plain = fixture.appointment(fixture.dayStart, employee, listOf(service), client = withoutAccount)
            val cancelled = fixture.appointment(fixture.dayStart, client = withoutAccount)
            fixture.appointment(fixture.dayStart, client = withoutAccount)
            val elsewhere = fixture.appointment(fixture.dayStart, businessId = fixture.otherBusinessId)
            suspendTransaction {
                fixture.appointments.markCompletedByUser(adjusted.id)
                fixture.appointments.adjustPrice(adjusted.id, PriceAdjustment.stub(price = Money.parse("USD 12")))
                fixture.appointments.markNoShow(noShow.id)
                fixture.appointments.markCompletedByUser(plain.id)
                fixture.appointments.cancel(cancelled.id, "Changed plans")
                fixture.appointments.markCompletedByUser(elsewhere.id)
            }

            whenn()
            val visits = suspendTransaction { fixture.sut.getClientVisits(fixture.businessId, null, null) }

            then()
            assertEquals(
                setOf(
                    AnalyticsClientVisit(
                        withAccount.id,
                        employee.id,
                        fixture.dayStart,
                        AppointmentStatus.COMPLETED,
                        1200,
                        true,
                    ),
                    AnalyticsClientVisit(
                        withAccount.id,
                        employee.id,
                        fixture.dayStart + 2.hours,
                        AppointmentStatus.NO_SHOW,
                        1000,
                        true,
                    ),
                    AnalyticsClientVisit(
                        withoutAccount.id,
                        employee.id,
                        fixture.dayStart,
                        AppointmentStatus.COMPLETED,
                        1000,
                        false,
                    ),
                ),
                visits.toSet(),
            )
            assertEquals(3, visits.size)
        }

    @Test
    fun `should give only the visits starting from the given time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val before = fixture.appointment(fixture.dayStart - 1.minutes)
        val from = fixture.appointment(fixture.dayStart)
        suspendTransaction {
            fixture.appointments.markCompletedByUser(before.id)
            fixture.appointments.markCompletedByUser(from.id)
        }

        whenn()
        val visits = suspendTransaction { fixture.sut.getClientVisits(fixture.businessId, null, fixture.dayStart) }

        then()
        assertEquals(listOf(from.client.id), visits.map { it.clientId })
    }

    @Test
    fun `should give only the visits of the given employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val own = fixture.appointment(fixture.dayStart, employee = employee)
        val other = fixture.appointment(fixture.dayStart)
        suspendTransaction {
            fixture.appointments.markCompletedByUser(own.id)
            fixture.appointments.markNoShow(other.id)
        }

        whenn()
        val visits = suspendTransaction { fixture.sut.getClientVisits(fixture.businessId, employee.userId, null) }

        then()
        assertEquals(listOf(own.client.id), visits.map { it.clientId })
    }

    @Test
    fun `should still give the visits of an erased client by id and without an account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = ClientSnapshot.stub(userId = Uuid.random())
        val visit = fixture.appointment(fixture.dayStart, client = client)
        suspendTransaction {
            fixture.appointments.markCompletedByUser(visit.id)
            fixture.appointments.anonymizeClient(fixture.businessId, client.id)
        }

        whenn()
        val visits = suspendTransaction { fixture.sut.getClientVisits(fixture.businessId, null, null) }

        then()
        assertEquals(listOf(client.id to false), visits.map { it.clientId to it.hasAccount })
    }

    @Test
    fun `should move a visit rescheduled within the edit window from the visits to the scheduled clients`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val visit = fixture.appointment(fixture.dayStart)
            suspendTransaction { fixture.appointments.markCompletedByUser(visit.id) }
            val rescheduledTo = fixture.dayStart + 3.days

            whenn()
            suspendTransaction {
                fixture.appointments.reopen(visit.id)
                fixture.appointments.update(fixture.appointments.get(visit.id).copy(date = rescheduledTo))
            }

            then()
            val visits = suspendTransaction { fixture.sut.getClientVisits(fixture.businessId, null, fixture.dayStart) }
            val scheduled = suspendTransaction {
                fixture.sut.getScheduledClientIds(fixture.businessId, null, fixture.dayStart + 1.days)
            }
            assertEquals(emptyList<AnalyticsClientVisit>(), visits)
            assertEquals(setOf(visit.client.id), scheduled)
        }

    @Test
    fun `should give each client with a scheduled appointment that has not started once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val now = fixture.dayStart + 12.hours
        val upcoming = ClientSnapshot.stub()
        fixture.appointment(now + 1.hours, client = upcoming)
        fixture.appointment(now + 2.days, client = upcoming)
        fixture.appointment(now, client = ClientSnapshot.stub())
        val cancelled = fixture.appointment(now + 1.hours, client = ClientSnapshot.stub())
        suspendTransaction { fixture.appointments.cancel(cancelled.id, "Changed plans") }
        fixture.appointment(now + 1.hours, businessId = fixture.otherBusinessId)

        whenn()
        val clientIds = suspendTransaction { fixture.sut.getScheduledClientIds(fixture.businessId, null, now) }

        then()
        assertEquals(setOf(upcoming.id), clientIds)
    }

    @Test
    fun `should give only the scheduled clients of the given employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val own = fixture.appointment(fixture.window.endExclusive, employee = employee)
        fixture.appointment(fixture.window.endExclusive)

        whenn()
        val clientIds = suspendTransaction {
            fixture.sut.getScheduledClientIds(fixture.businessId, employee.userId, fixture.dayStart)
        }

        then()
        assertEquals(setOf(own.client.id), clientIds)
    }

    @Test
    fun `should give the earliest start of the appointments that end late enough but start before the bound`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val bound = fixture.dayStart
            val long = listOf(ServiceSnapshot.stub(duration = 3.days + 1.hours))
            fixture.appointment(bound - 3.days, services = long)
            fixture.appointment(bound - 2.days, services = long)
            fixture.appointment(bound - 10.days)
            fixture.appointment(bound + 1.hours, services = long)
            fixture.appointment(bound - 5.days, services = long, businessId = fixture.otherBusinessId)

            whenn()
            val earliest = suspendTransaction {
                fixture.sut.getEarliestStartEndingFrom(
                    fixture.businessId,
                    null,
                    endingFrom = bound,
                    startingBefore = bound,
                )
            }

            then()
            assertEquals(bound - 3.days, earliest)
        }

    @Test
    fun `should give no earliest start when no appointment before the bound ends late enough`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        fixture.appointment(fixture.dayStart - 1.hours)

        whenn()
        val earliest = suspendTransaction {
            fixture.sut.getEarliestStartEndingFrom(
                fixture.businessId,
                null,
                endingFrom = fixture.dayStart,
                startingBefore = fixture.dayStart,
            )
        }

        then()
        assertNull(earliest)
    }

    @Test
    fun `should give the earliest start of the given employee's appointments only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = EmployeeSnapshot.stub()
        val long = listOf(ServiceSnapshot.stub(duration = 3.days))
        fixture.appointment(fixture.dayStart - 2.days, employee = employee, services = long)
        fixture.appointment(fixture.dayStart - 3.days + 1.hours, services = long)

        whenn()
        val earliest = suspendTransaction {
            fixture.sut.getEarliestStartEndingFrom(
                fixture.businessId,
                employee.userId,
                endingFrom = fixture.dayStart,
                startingBefore = fixture.dayStart,
            )
        }

        then()
        assertEquals(fixture.dayStart - 2.days, earliest)
    }
}
