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
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentsOnboardingCounts
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.RequestClientSnapshot
import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class AppointmentsOnboardingDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(
            AppointmentBusinessTable,
            WorkingHoursTable,
            DayOffsTable,
            ExtraWorkDaysTable,
            AppointmentTable,
            AppointmentServicesTable,
            PriceAdjustmentTable,
            PriceAdjustmentServicesTable,
            AppointmentRequestTable,
            AppointmentRequestServicesTable,
        )
        val sut = AppointmentsOnboardingDataSourceImpl()
        val subscriptionSut = AppointmentSubscriptionDataSourceImpl()
        val appointmentSut = AppointmentDataSourceImpl(testSnapshotCipher())
        val requestSut = AppointmentRequestDataSourceImpl(InMemoryCacheClient(), testSnapshotCipher())

        suspend fun attach(demo: Boolean = false): Uuid {
            val snapshot = BusinessSnapshot.stub(demo = demo)
            suspendTransaction { subscriptionSut.attachBusiness(snapshot) }
            return snapshot.id
        }

        suspend fun disable(businessId: Uuid) {
            suspendTransaction { subscriptionSut.disableBusiness(businessId) }
        }

        suspend fun requestBooking(businessId: Uuid) {
            suspendTransaction { requestSut.create(AppointmentRequest.stub(businessId = businessId)) }
        }

        suspend fun bookAsClient(businessId: Uuid) {
            suspendTransaction { appointmentSut.create(AppointmentRequest.stub(businessId = businessId)) }
        }

        suspend fun bookAsStaff(businessId: Uuid) {
            val clientOfSomeoneElse = AppointmentRequest.stub(businessId = businessId)
                .copy(client = RequestClientSnapshot.stub())
            suspendTransaction { appointmentSut.create(clientOfSomeoneElse) }
        }

        suspend fun countStages(): AppointmentsOnboardingCounts {
            return suspendTransaction { sut.countStages() }
        }
    }

    @Test
    fun `should count nothing when no business takes appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val counts = fixture.countStages()

        then()
        assertEquals(AppointmentsOnboardingCounts.stub(), counts)
    }

    @Test
    fun `should count the businesses that currently take appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.attach()
        fixture.attach()
        fixture.disable(fixture.attach())

        whenn()
        val counts = fixture.countStages()

        then()
        assertEquals(2, counts.appointmentsEnabled)
    }

    @Test
    fun `should count a business with a booking request as requested`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.requestBooking(fixture.attach())

        whenn()
        val counts = fixture.countStages()

        then()
        assertEquals(1, counts.bookingRequested)
    }

    @Test
    fun `should count a business whose client booked an appointment as requested`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.bookAsClient(fixture.attach())

        whenn()
        val counts = fixture.countStages()

        then()
        assertEquals(1, counts.bookingRequested)
    }

    @Test
    fun `should not count a business with only staff bookings as requested`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.bookAsStaff(fixture.attach())

        whenn()
        val counts = fixture.countStages()

        then()
        assertEquals(0, counts.bookingRequested)
    }

    @Test
    fun `should count a business with several appointments once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.attach()
        fixture.bookAsStaff(businessId)
        fixture.bookAsClient(businessId)
        fixture.requestBooking(fixture.attach())

        whenn()
        val counts = fixture.countStages()

        then()
        assertEquals(1, counts.withAppointment)
        assertEquals(2, counts.bookingRequested)
    }

    @Test
    fun `should leave a demo business out of every stage`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val demo = fixture.attach(demo = true)
        fixture.requestBooking(demo)
        fixture.bookAsClient(demo)

        whenn()
        val counts = fixture.countStages()

        then()
        assertEquals(AppointmentsOnboardingCounts.stub(), counts)
    }
}
