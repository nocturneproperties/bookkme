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
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.PriceAdjustment
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class AppointmentDataSourceImplPriceTest {

    private data class StoredPrice(val currency: String, val scale: Int, val base: Long, val final: Long)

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
        val businessId: Uuid = Uuid.random()

        suspend fun setup() {
            suspendTransaction {
                AppointmentSubscriptionDataSourceImpl().attachBusiness(BusinessSnapshot.stub(id = businessId))
                AppointmentSettingsDataSourceImpl().create(AppointmentSettings.stub(businessId))
            }
        }

        fun request(vararg prices: String): AppointmentRequest {
            return AppointmentRequest.stub(businessId = businessId)
                .copy(services = prices.map { ServiceSnapshot.stub(price = Money.parse(it)) })
        }

        suspend fun storedPrice(id: Uuid): StoredPrice = suspendTransaction {
            val row = AppointmentTable
                .selectAll()
                .where { AppointmentTable.id eq id }
                .single()
            StoredPrice(
                currency = row[AppointmentTable.priceCurrency],
                scale = row[AppointmentTable.priceScale],
                base = row[AppointmentTable.basePriceUnscaled],
                final = row[AppointmentTable.finalPriceUnscaled],
            )
        }
    }

    @Test
    fun `should store the sum of the requested services as base and final price when approving a request`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val request = fixture.request("USD 12.50", "USD 12.50", "USD 30")

            whenn()
            val created = suspendTransaction { fixture.sut.create(request) }

            then()
            assertEquals(StoredPrice("USD", 2, 5500, 5500), fixture.storedPrice(created.id))
        }

    @Test
    fun `should store the sum of the services as base and final price when creating an appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val appointment = Appointment.stub(businessId = fixture.businessId)
            .copy(services = listOf(ServiceSnapshot.stub(price = Money.parse("JPY 1500"))))

        whenn()
        val created = suspendTransaction { fixture.sut.create(appointment) }

        then()
        assertEquals(StoredPrice("JPY", 0, 1500, 1500), fixture.storedPrice(created.id))
    }

    @Test
    fun `should recompute both prices when the services of an appointment change`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.request("USD 10")) }
        val services = listOf(ServiceSnapshot.stub(price = Money.parse("USD 7.25")))

        whenn()
        suspendTransaction { fixture.sut.update(created.copy(services = services)) }

        then()
        assertEquals(StoredPrice("USD", 2, 725, 725), fixture.storedPrice(created.id))
    }

    @Test
    fun `should set the adjusted price as final price and keep the base price`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.request("USD 10")) }

        whenn()
        suspendTransaction {
            fixture.sut.adjustPrice(created.id, PriceAdjustment.stub(price = Money.parse("USD 14.99")))
        }

        then()
        assertEquals(StoredPrice("USD", 2, 1000, 1499), fixture.storedPrice(created.id))
    }

    @Test
    fun `should keep the adjusted price as final price when the services of an adjusted appointment change`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val created = suspendTransaction { fixture.sut.create(fixture.request("USD 10")) }
            suspendTransaction {
                fixture.sut.adjustPrice(created.id, PriceAdjustment.stub(price = Money.parse("USD 8")))
            }
            val services = listOf(ServiceSnapshot.stub(price = Money.parse("USD 20")))

            whenn()
            suspendTransaction { fixture.sut.update(created.copy(services = services)) }

            then()
            assertEquals(StoredPrice("USD", 2, 2000, 800), fixture.storedPrice(created.id))
        }

    @Test
    fun `should reset the final price to the base price when reopening removes the adjustment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.create(fixture.request("USD 10")) }
        suspendTransaction {
            fixture.sut.markCompletedByUser(created.id)
            fixture.sut.adjustPrice(created.id, PriceAdjustment.stub(price = Money.parse("USD 25")))
        }

        whenn()
        suspendTransaction { fixture.sut.reopen(created.id) }

        then()
        assertEquals(StoredPrice("USD", 2, 1000, 1000), fixture.storedPrice(created.id))
    }
}
