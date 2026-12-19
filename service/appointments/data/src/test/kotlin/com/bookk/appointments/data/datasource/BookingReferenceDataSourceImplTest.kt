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
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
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

internal class BookingReferenceDataSourceImplTest {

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
        val sut = BookingReferenceDataSourceImpl()
        val requestSut = AppointmentRequestDataSourceImpl(InMemoryCacheClient(), testSnapshotCipher())
        val appointmentSut = AppointmentDataSourceImpl(testSnapshotCipher())
        val subscriptionSut = AppointmentSubscriptionDataSourceImpl()

        suspend fun attachBusiness(): Uuid {
            val snapshot = BusinessSnapshot.stub()
            suspendTransaction { subscriptionSut.attachBusiness(snapshot) }
            return snapshot.id
        }

        suspend fun request(businessId: Uuid, reference: Int) {
            suspendTransaction {
                requestSut.create(AppointmentRequest.stub(businessId = businessId, reference = reference))
            }
        }

        suspend fun appointment(businessId: Uuid, reference: Int) {
            suspendTransaction {
                appointmentSut.create(Appointment.stub(businessId = businessId, reference = reference))
            }
        }
    }

    @Test
    fun `should give the candidates an appointment or a request of the business already has`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.attachBusiness()
        fixture.appointment(businessId, 111_111)
        fixture.request(businessId, 222_222)

        whenn()
        val taken = suspendTransaction { fixture.sut.getTaken(businessId, listOf(111_111, 222_222, 333_333)) }

        then()
        assertEquals(setOf(111_111, 222_222), taken)
    }

    @Test
    fun `should not count the references of another business as taken`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.attachBusiness()
        val otherBusinessId = fixture.attachBusiness()
        fixture.appointment(otherBusinessId, 111_111)
        fixture.request(otherBusinessId, 222_222)

        whenn()
        val taken = suspendTransaction { fixture.sut.getTaken(businessId, listOf(111_111, 222_222)) }

        then()
        assertEquals(emptySet<Int>(), taken)
    }

    @Test
    fun `should give nothing for no candidates`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.attachBusiness()
        fixture.appointment(businessId, 111_111)

        whenn()
        val taken = suspendTransaction { fixture.sut.getTaken(businessId, emptyList()) }

        then()
        assertEquals(emptySet<Int>(), taken)
    }
}
