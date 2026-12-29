package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.PendingRequestRef
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.appointments.domain.datasource.DeletedClientDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.library.serializer.moneyFormatter
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.appointments.client.api.event.CancellationReasonKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import library.encryption.test.ShredRecordingSubjectKeys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DeleteClientAppointmentDataImplTest {

    private class SutFixture {
        val deletedClientDataSource = mockk<DeletedClientDataSource>()
        val appointmentDataSource = mockk<AppointmentDataSource>()
        val requestDataSource = mockk<AppointmentRequestDataSource>()
        val statsDataSource = mockk<ClientAppointmentStatsDataSource>()
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val eventProducer = mockk<StandardEventProducer>()
        val transactionManager = mockk<TransactionManager>()
        val writesInTransaction = mutableListOf<Boolean>()
        val sentEvents = mutableListOf<AppointmentEvent>()
        val sentInTransaction = mutableListOf<Boolean>()
        val subjectKeys = ShredRecordingSubjectKeys(transactionManager::isInTransaction)
        val sut = DeleteClientAppointmentDataImpl(
            deletedClientDataSource,
            appointmentDataSource,
            requestDataSource,
            statsDataSource,
            subscriptionDataSource,
            eventProducer,
            subjectKeys,
            transactionManager,
        )

        fun stubErasure(
            businessId: Uuid,
            clientId: Uuid,
            upcoming: List<Appointment> = emptyList(),
            pendingRequests: List<PendingRequestRef> = emptyList(),
        ) {
            transactionManager.mockTransaction()
            coEvery { requestDataSource.getPendingOfClientForUpdate(businessId, clientId) } returns pendingRequests
            coEvery { deletedClientDataSource.markDeleted(businessId, clientId) } coAnswers { recordWrite() }
            coEvery {
                appointmentDataSource.getUpcomingIdsOfClientForUpdate(businessId, clientId, any())
            } returns upcoming.map { it.id }
            coEvery { appointmentDataSource.getAllByIds(upcoming.map { it.id }) } returns upcoming
            coEvery { appointmentDataSource.cancelAll(any(), any()) } coAnswers {
                recordWrite()
                emptyList()
            }
            coEvery { appointmentDataSource.anonymizeClient(businessId, clientId) } coAnswers { recordWrite() }
            coEvery { statsDataSource.deleteForClient(businessId, clientId) } coAnswers { recordWrite() }
            coEvery { requestDataSource.deleteForClient(businessId, clientId) } coAnswers { recordWrite() }
            coEvery { eventProducer.send(any<AppointmentEvent>(), any()) } coAnswers {
                sentEvents += firstArg<AppointmentEvent>()
                sentInTransaction += transactionManager.isInTransaction()
            }
        }

        private suspend fun recordWrite() {
            writesInTransaction += transactionManager.isInTransaction()
        }

        fun employeeNotifications() = sentEvents.filterIsInstance<AppointmentEvent.CancelledForDeletedClient>()

        fun clientNotifications() = sentEvents.filterIsInstance<AppointmentEvent.Cancelled>()

        fun resolvedRequests(): List<PendingRequestRef> {
            return sentEvents.filterIsInstance<AppointmentEvent.RequestResolved>()
                .map { PendingRequestRef(it.requestId, it.employeeUserId) }
        }
    }

    private fun AppointmentEvent.Cancelled.withoutKeyAndTime() = copy(
        idempotencyKey = "",
        occurredAt = Instant.DISTANT_PAST,
    )

    @Test
    fun `should erase the client from the business's appointments and requests in one transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        fixture.stubErasure(businessId, clientId)

        whenn()
        val result = fixture.sut(businessId, clientId)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.appointmentDataSource.anonymizeClient(businessId, clientId) }
        coVerify(exactly = 1) { fixture.requestDataSource.deleteForClient(businessId, clientId) }
        assertEquals(listOf(true, true, true, true, true), fixture.writesInTransaction)
    }

    @Test
    fun `should record the deletion, lock and read the upcoming appointments, then write`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = BusinessSnapshot.stub()
        val clientId = Uuid.random()
        val upcoming = Appointment.stub(businessId = business.id)
        fixture.stubErasure(business.id, clientId, upcoming = listOf(upcoming))
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(business.id) } returns business

        whenn()
        fixture.sut(business.id, clientId)

        then()
        coVerifyOrder {
            fixture.deletedClientDataSource.markDeleted(business.id, clientId)
            fixture.appointmentDataSource.getUpcomingIdsOfClientForUpdate(business.id, clientId, any())
            fixture.requestDataSource.getPendingOfClientForUpdate(business.id, clientId)
            fixture.appointmentDataSource.getAllByIds(listOf(upcoming.id))
            fixture.subscriptionDataSource.getBusinessSnapshot(business.id)
            fixture.appointmentDataSource.cancelAll(listOf(upcoming.id), any())
            fixture.appointmentDataSource.anonymizeClient(business.id, clientId)
            fixture.statsDataSource.deleteForClient(business.id, clientId)
            fixture.requestDataSource.deleteForClient(business.id, clientId)
        }
    }

    @Test
    fun `should look for the client's appointments that start from now on`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val startingAfter = mutableListOf<Instant>()
        fixture.stubErasure(businessId, clientId)
        coEvery {
            fixture.appointmentDataSource.getUpcomingIdsOfClientForUpdate(businessId, clientId, capture(startingAfter))
        } returns emptyList()
        val before = Clock.System.now()

        whenn()
        val result = fixture.sut(businessId, clientId)

        then()
        assertTrue(result.isSuccess)
        assertTrue(startingAfter.single() in before..(before + 5.seconds))
    }

    @Test
    fun `should cancel the client's upcoming appointments with the removal reason`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = BusinessSnapshot.stub()
        val clientId = Uuid.random()
        val upcoming = listOf(Appointment.stub(businessId = business.id), Appointment.stub(businessId = business.id))
        fixture.stubErasure(business.id, clientId, upcoming = upcoming)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(business.id) } returns business

        whenn()
        val result = fixture.sut(business.id, clientId)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.appointmentDataSource.cancelAll(upcoming.map { it.id }, "Client was removed by the business")
        }
    }

    @Test
    fun `should not read the business when no upcoming appointment is cancelled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        fixture.stubErasure(businessId, clientId)

        whenn()
        val result = fixture.sut(businessId, clientId)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.subscriptionDataSource.getBusinessSnapshot(any()) }
    }

    @Test
    fun `should not tell the employees that the business removed the client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = BusinessSnapshot.stub()
        val clientId = Uuid.random()
        val appointments = List(2) {
            Appointment.stub(businessId = business.id)
                .let { it.copy(client = it.client.copy(id = clientId, userId = Uuid.random())) }
        }
        fixture.stubErasure(business.id, clientId, upcoming = appointments)
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(business.id) } returns business

        whenn()
        val result = fixture.sut(business.id, clientId)

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.employeeNotifications().isEmpty())
        assertEquals(2, fixture.clientNotifications().size)
        assertTrue(fixture.sentInTransaction.all { it })
    }

    @Test
    fun `should tell a client with an account that their appointment was cancelled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = BusinessSnapshot.stub()
        val clientId = Uuid.random()
        val appointment = Appointment.stub(businessId = business.id)
            .let { it.copy(client = it.client.copy(id = clientId, userId = Uuid.random())) }
        fixture.stubErasure(business.id, clientId, upcoming = listOf(appointment))
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(business.id) } returns business

        whenn()
        val result = fixture.sut(business.id, clientId)

        then()
        assertTrue(result.isSuccess)
        val expected = AppointmentEvent.Cancelled(
            clientUserId = appointment.client.userId,
            employeeUserId = appointment.employee.userId,
            from = appointment.date,
            to = appointment.dateEnd,
            timeZone = business.timeZone,
            businessName = business.name,
            price = moneyFormatter.print(appointment.totalAmount),
            reason = "Client was removed by the business",
            appointmentId = appointment.id,
            businessId = appointment.businessId,
            idempotencyKey = "",
            occurredAt = Instant.DISTANT_PAST,
            reasonKind = CancellationReasonKind.CLIENT_REMOVED,
        )
        assertEquals(listOf(expected), fixture.clientNotifications().map { it.withoutKeyAndTime() })
    }

    @Test
    fun `should notify nobody and not read the business when the client has no account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = BusinessSnapshot.stub()
        val clientId = Uuid.random()
        val appointment = Appointment.stub(businessId = business.id)
            .let { it.copy(client = it.client.copy(id = clientId, userId = null)) }
        fixture.stubErasure(business.id, clientId, upcoming = listOf(appointment))
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(business.id) } returns business

        whenn()
        val result = fixture.sut(business.id, clientId)

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.sentEvents.isEmpty())
        coVerify(exactly = 0) { fixture.subscriptionDataSource.getBusinessSnapshot(any()) }
    }

    @Test
    fun `should still erase the client when the business is no longer known`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val appointment = Appointment.stub(businessId = businessId)
            .let { it.copy(client = it.client.copy(id = clientId, userId = Uuid.random())) }
        fixture.stubErasure(businessId, clientId, upcoming = listOf(appointment))
        coEvery { fixture.subscriptionDataSource.getBusinessSnapshot(businessId) } returns null

        whenn()
        val result = fixture.sut(businessId, clientId)

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.sentEvents.isEmpty())
        coVerify(exactly = 1) { fixture.appointmentDataSource.anonymizeClient(businessId, clientId) }
    }

    @Test
    fun `should send nothing when no upcoming appointment was cancelled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        fixture.stubErasure(businessId, clientId)

        whenn()
        val result = fixture.sut(businessId, clientId)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.eventProducer.send(any<AppointmentEvent>(), any()) }
    }

    @Test
    fun `should tell each employee in the transaction that the client's pending request is resolved`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val businessId = Uuid.random()
            val clientId = Uuid.random()
            val pending = listOf(PendingRequestRef.stub(), PendingRequestRef.stub())
            fixture.stubErasure(businessId, clientId, pendingRequests = pending)

            whenn()
            val result = fixture.sut(businessId, clientId)

            then()
            assertTrue(result.isSuccess)
            assertEquals(pending, fixture.resolvedRequests())
            assertTrue(fixture.sentInTransaction.all { it })
            coVerify(exactly = 0) { fixture.subscriptionDataSource.getBusinessSnapshot(any()) }
        }

    @Test
    fun `should fail so the event is retried when a write fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        fixture.stubErasure(businessId, clientId)
        coEvery { fixture.appointmentDataSource.anonymizeClient(businessId, clientId) } throws
            IllegalStateException("database down")

        whenn()
        val result = fixture.sut(businessId, clientId)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should shred the client's key in the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        fixture.stubErasure(businessId, clientId)

        whenn()
        fixture.sut(businessId, clientId)

        then()
        assertEquals(setOf(clientId), fixture.subjectKeys.shreddedInTransaction)
    }

    @Test
    fun `should delete the client's appointment counts after erasing their appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        fixture.stubErasure(businessId, clientId)

        whenn()
        val result = fixture.sut(businessId, clientId)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.appointmentDataSource.anonymizeClient(businessId, clientId)
            fixture.statsDataSource.deleteForClient(businessId, clientId)
        }
        coVerify(exactly = 0) { fixture.statsDataSource.recordAll(any()) }
    }
}
