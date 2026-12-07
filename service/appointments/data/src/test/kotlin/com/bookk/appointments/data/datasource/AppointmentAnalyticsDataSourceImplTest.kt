package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentRequestServicesTable
import com.bookk.appointments.data.orm.table.AppointmentRequestTable
import com.bookk.appointments.data.orm.table.AppointmentServicesTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentServicesTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentTable
import com.bookk.appointments.data.orm.table.SettingsTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.AdditionalService
import com.bookk.appointments.domain.api.entity.AnalyticsAppointment
import com.bookk.appointments.domain.api.entity.AnalyticsCompletedVisit
import com.bookk.appointments.domain.api.entity.AnalyticsRequest
import com.bookk.appointments.domain.api.entity.AnalyticsServiceLine
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.PriceAdjustment
import com.bookk.appointments.domain.api.entity.PriceUnit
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
        ): Appointment = suspendTransaction {
            appointments.create(
                Appointment.stub(businessId = businessId, date = date).copy(employee = employee, services = services),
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
    fun `should give the currency and scale of the business's prices`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        fixture.appointment(fixture.dayStart, services = listOf(ServiceSnapshot.stub(price = Money.parse("EUR 5"))))

        whenn()
        val unit = suspendTransaction { fixture.sut.getPriceUnit(fixture.businessId) }

        then()
        assertEquals(PriceUnit("EUR", 2), unit)
    }

    @Test
    fun `should give no price unit for a business without appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        fixture.appointment(fixture.dayStart, businessId = fixture.otherBusinessId)

        whenn()
        val unit = suspendTransaction { fixture.sut.getPriceUnit(fixture.businessId) }

        then()
        assertNull(unit)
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
        val declined = suspendTransaction { fixture.requests.decline(inside.id, "Busy") }
        fixture.request(fixture.dayStart - 1.minutes)
        fixture.request(fixture.dayStart + 2.hours, businessId = fixture.otherBusinessId)

        whenn()
        val found = suspendTransaction { fixture.sut.getRequests(fixture.businessId, null, fixture.window) }

        then()
        assertEquals(
            listOf(
                AnalyticsRequest(
                    employeeId = employee.id,
                    createdAt = fixture.dayStart + 2.hours,
                    status = AppointmentRequestStatus.DECLINED,
                    resolvedAt = declined.resolvedAt,
                ),
            ),
            found,
        )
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
}
