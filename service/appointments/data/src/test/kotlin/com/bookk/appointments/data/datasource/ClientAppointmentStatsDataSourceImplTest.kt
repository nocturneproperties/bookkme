package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.ClientAppointmentStatsTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.ClientAppointmentStats
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class ClientAppointmentStatsDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(
            AppointmentBusinessTable,
            WorkingHoursTable,
            DayOffsTable,
            ExtraWorkDaysTable,
            ClientAppointmentStatsTable,
        )
        val sut = ClientAppointmentStatsDataSourceImpl()
        val subscriptions = AppointmentSubscriptionDataSourceImpl()

        suspend fun business(): Uuid {
            val snapshot = BusinessSnapshot.stub()
            suspendTransaction { subscriptions.attachBusiness(snapshot) }
            return snapshot.id
        }

        suspend fun book(businessId: Uuid, clientId: Uuid, status: AppointmentStatus = AppointmentStatus.SCHEDULED) {
            record(businessId, clientId, from = null, to = status)
        }

        suspend fun record(businessId: Uuid, clientId: Uuid, from: AppointmentStatus?, to: AppointmentStatus?) {
            suspendTransaction { sut.record(AppointmentStatusChange(businessId, clientId, from, to)) }
        }

        suspend fun stats(businessId: Uuid, clientId: Uuid): ClientAppointmentStats {
            return suspendTransaction { sut.get(businessId, clientId) }
        }

        suspend fun statsRows(): Long {
            return suspendTransaction { ClientAppointmentStatsTable.selectAll().count() }
        }
    }

    @Test
    fun `should return zero counts for a client without appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()

        whenn()
        val stats = fixture.stats(businessId, clientId)

        then()
        assertEquals(ClientAppointmentStats(clientId, appointmentCount = 0, noShowCount = 0), stats)
    }

    @Test
    fun `should count every new appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()

        whenn()
        repeat(2) { fixture.book(businessId, clientId) }

        then()
        assertEquals(
            ClientAppointmentStats(clientId, appointmentCount = 2, noShowCount = 0),
            fixture.stats(businessId, clientId),
        )
    }

    @Test
    fun `should count a new no-show as an appointment and a no-show`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()

        whenn()
        fixture.book(businessId, clientId, AppointmentStatus.NO_SHOW)

        then()
        assertEquals(
            ClientAppointmentStats(clientId, appointmentCount = 1, noShowCount = 1),
            fixture.stats(businessId, clientId),
        )
    }

    @Test
    fun `should not count a new appointment that is already cancelled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()

        whenn()
        fixture.book(businessId, clientId, AppointmentStatus.CANCELLED)

        then()
        assertEquals(0L, fixture.statsRows())
    }

    @Test
    fun `should keep the counts of each business apart for the same client id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val otherBusinessId = fixture.business()
        val clientId = Uuid.random()
        fixture.book(otherBusinessId, clientId)

        whenn()
        fixture.book(businessId, clientId)
        fixture.book(businessId, clientId)

        then()
        assertEquals(2, fixture.stats(businessId, clientId).appointmentCount)
        assertEquals(1, fixture.stats(otherBusinessId, clientId).appointmentCount)
    }

    @Test
    fun `should uncount a cancelled appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        repeat(2) { fixture.book(businessId, clientId) }

        whenn()
        fixture.record(businessId, clientId, from = AppointmentStatus.SCHEDULED, to = AppointmentStatus.CANCELLED)

        then()
        assertEquals(1, fixture.stats(businessId, clientId).appointmentCount)
    }

    @Test
    fun `should count a no-show as an appointment and a no-show`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        fixture.book(businessId, clientId)

        whenn()
        fixture.record(businessId, clientId, from = AppointmentStatus.SCHEDULED, to = AppointmentStatus.NO_SHOW)

        then()
        assertEquals(
            ClientAppointmentStats(clientId, appointmentCount = 1, noShowCount = 1),
            fixture.stats(businessId, clientId),
        )
    }

    @Test
    fun `should not count a no-show twice when it is marked again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        fixture.book(businessId, clientId, AppointmentStatus.NO_SHOW)

        whenn()
        fixture.record(businessId, clientId, from = AppointmentStatus.NO_SHOW, to = AppointmentStatus.NO_SHOW)

        then()
        assertEquals(1, fixture.stats(businessId, clientId).noShowCount)
    }

    @Test
    fun `should stop counting a no-show once it is marked completed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        fixture.book(businessId, clientId, AppointmentStatus.NO_SHOW)

        whenn()
        fixture.record(businessId, clientId, from = AppointmentStatus.NO_SHOW, to = AppointmentStatus.COMPLETED)

        then()
        assertEquals(
            ClientAppointmentStats(clientId, appointmentCount = 1, noShowCount = 0),
            fixture.stats(businessId, clientId),
        )
    }

    @Test
    fun `should stop counting both when a no-show is cancelled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        fixture.book(businessId, clientId, AppointmentStatus.NO_SHOW)

        whenn()
        fixture.record(businessId, clientId, from = AppointmentStatus.NO_SHOW, to = AppointmentStatus.CANCELLED)

        then()
        assertEquals(
            ClientAppointmentStats(clientId, appointmentCount = 0, noShowCount = 0),
            fixture.stats(businessId, clientId),
        )
    }

    @Test
    fun `should uncount a deleted appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        fixture.book(businessId, clientId, AppointmentStatus.NO_SHOW)

        whenn()
        fixture.record(businessId, clientId, from = AppointmentStatus.NO_SHOW, to = null)

        then()
        assertEquals(
            ClientAppointmentStats(clientId, appointmentCount = 0, noShowCount = 0),
            fixture.stats(businessId, clientId),
        )
    }

    @Test
    fun `should not count again an erased client whose past appointment changes status`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()

        whenn()
        fixture.record(businessId, clientId, from = AppointmentStatus.COMPLETED, to = AppointmentStatus.NO_SHOW)

        then()
        assertEquals(0L, fixture.statsRows())
    }

    @Test
    fun `should uncount each appointment cancelled in bulk for its own client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        val otherClientId = Uuid.random()
        repeat(3) { fixture.book(businessId, clientId) }
        fixture.book(businessId, otherClientId, AppointmentStatus.NO_SHOW)
        val cancellations = listOf(
            AppointmentStatusChange.stub(businessId, clientId),
            AppointmentStatusChange.stub(businessId, clientId),
            AppointmentStatusChange.stub(businessId, otherClientId, from = AppointmentStatus.NO_SHOW),
        )

        whenn()
        suspendTransaction { fixture.sut.recordAll(cancellations) }

        then()
        assertEquals(1, fixture.stats(businessId, clientId).appointmentCount)
        assertEquals(
            ClientAppointmentStats(otherClientId, appointmentCount = 0, noShowCount = 0),
            fixture.stats(businessId, otherClientId),
        )
    }

    @Test
    fun `should count new appointments recorded together`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        val created = listOf(
            AppointmentStatusChange.stub(businessId, clientId, from = null, to = AppointmentStatus.COMPLETED),
            AppointmentStatusChange.stub(businessId, clientId, from = null, to = AppointmentStatus.NO_SHOW),
        )

        whenn()
        suspendTransaction { fixture.sut.recordAll(created) }

        then()
        assertEquals(
            ClientAppointmentStats(clientId, appointmentCount = 2, noShowCount = 1),
            fixture.stats(businessId, clientId),
        )
    }

    @Test
    fun `should not count again erased clients whose appointments are cancelled in bulk`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()

        whenn()
        suspendTransaction { fixture.sut.recordAll(listOf(AppointmentStatusChange.stub(businessId))) }

        then()
        assertEquals(0L, fixture.statsRows())
    }

    @Test
    fun `should move the counts of merged clients onto the client they merge into`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        val mergedId = Uuid.random()
        val otherMergedId = Uuid.random()
        fixture.book(businessId, clientId)
        fixture.book(businessId, mergedId, AppointmentStatus.NO_SHOW)
        repeat(2) { fixture.book(businessId, otherMergedId) }

        whenn()
        suspendTransaction { fixture.sut.mergeClients(businessId, listOf(mergedId, otherMergedId), clientId) }

        then()
        assertEquals(
            ClientAppointmentStats(clientId, appointmentCount = 4, noShowCount = 1),
            fixture.stats(businessId, clientId),
        )
        assertEquals(ClientAppointmentStats.none(mergedId), fixture.stats(businessId, mergedId))
        assertEquals(1L, fixture.statsRows())
    }

    @Test
    fun `should create the counts of a client that had none before the merge`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        val mergedId = Uuid.random()
        fixture.book(businessId, mergedId)

        whenn()
        suspendTransaction { fixture.sut.mergeClients(businessId, listOf(mergedId), clientId) }

        then()
        assertEquals(1, fixture.stats(businessId, clientId).appointmentCount)
    }

    @Test
    fun `should only merge the counts of the given business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val otherBusinessId = fixture.business()
        val clientId = Uuid.random()
        val mergedId = Uuid.random()
        fixture.book(otherBusinessId, mergedId)

        whenn()
        suspendTransaction { fixture.sut.mergeClients(businessId, listOf(mergedId), clientId) }

        then()
        assertEquals(1, fixture.stats(otherBusinessId, mergedId).appointmentCount)
        assertEquals(1L, fixture.statsRows())
    }

    @Test
    fun `should remove the counts of an erased client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clientId = Uuid.random()
        val otherClientId = Uuid.random()
        fixture.book(businessId, clientId)
        fixture.book(businessId, otherClientId)

        whenn()
        suspendTransaction { fixture.sut.deleteForClient(businessId, clientId) }

        then()
        assertEquals(ClientAppointmentStats.none(clientId), fixture.stats(businessId, clientId))
        assertEquals(1L, fixture.statsRows())
    }

    @Test
    fun `should delete the counts of the given clients in every business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val otherBusinessId = fixture.business()
        val clientId = Uuid.random()
        val otherClientId = Uuid.random()
        val keptClientId = Uuid.random()
        fixture.book(businessId, clientId)
        fixture.book(otherBusinessId, otherClientId)
        fixture.book(businessId, keptClientId)

        whenn()
        suspendTransaction { fixture.sut.deleteForClients(setOf(clientId, otherClientId)) }

        then()
        assertEquals(1L, fixture.statsRows())
        assertEquals(1, fixture.stats(businessId, keptClientId).appointmentCount)
    }

    @Test
    fun `should remove the counts of a deleted business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val otherBusinessId = fixture.business()
        fixture.book(businessId, Uuid.random())
        fixture.book(otherBusinessId, Uuid.random())

        whenn()
        suspendTransaction { fixture.subscriptions.detachBusinesses(listOf(businessId)) }

        then()
        assertEquals(1L, fixture.statsRows())
    }
}
