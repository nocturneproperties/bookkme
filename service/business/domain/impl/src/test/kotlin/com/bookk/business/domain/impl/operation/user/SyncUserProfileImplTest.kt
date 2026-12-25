package com.bookk.business.domain.impl.operation.user

import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.entity.ClientDetailsChange
import com.bookk.business.domain.api.client.entity.ClientMerge
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.business.client.api.event.BusinessEvent
import com.bookk.server.business.client.api.event.ClientDetails
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import library.encryption.test.ShredRecordingSubjectKeys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SyncUserProfileImplTest {

    private class SutFixture {
        val clientDataSource = mockk<ClientDataSource>()
        val employeeDataSource = mockk<EmployeeDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val subjectKeys = ShredRecordingSubjectKeys(transactionManager::isInTransaction)
        val sut = SyncUserProfileImpl(
            transactionManager,
            clientDataSource,
            employeeDataSource,
            eventProducer,
            subjectKeys,
        )

        init {
            coEvery { clientDataSource.findClientMergesForUser(any(), any(), any()) } returns emptyList()
            coEvery { clientDataSource.deleteClients(any()) } returns Unit
            coEvery { clientDataSource.suspendClients(any()) } returns Unit
        }
    }

    @Test
    fun `should sync profile to integrated clients when matching user exists`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery {
                clientDataSource.updateIntegratedClients(userId, "John", "Doe", "john@doe.com", any(), any(), any())
            } returns emptyList()
            coEvery {
                employeeDataSource.updateIntegratedEmployees(userId, "John", "Doe", "john@doe.com", any(), any())
            } returns 0
        }

        whenn()
        val result = fixture.sut(userId, "John", "Doe", "john@doe.com", null, null, Instant.fromEpochMilliseconds(1000))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.clientDataSource.updateIntegratedClients(userId, "John", "Doe", "john@doe.com", any(), any(), any())
        }
    }

    @Test
    fun `should sync profile to employees linked to user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery {
                clientDataSource.updateIntegratedClients(userId, "John", "Doe", "john@doe.com", any(), any(), any())
            } returns emptyList()
            coEvery {
                employeeDataSource.updateIntegratedEmployees(userId, "John", "Doe", "john@doe.com", any(), any())
            } returns 1
        }

        whenn()
        val result = fixture.sut(userId, "John", "Doe", "john@doe.com", null, null, Instant.fromEpochMilliseconds(1000))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.employeeDataSource.updateIntegratedEmployees(userId, "John", "Doe", "john@doe.com", any(), any())
        }
    }

    @Test
    fun `should succeed as no-op when no integrated client or employee matches user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery {
                clientDataSource.updateIntegratedClients(userId, "John", "Doe", "john@doe.com", any(), any(), any())
            } returns emptyList()
            coEvery {
                employeeDataSource.updateIntegratedEmployees(userId, "John", "Doe", "john@doe.com", any(), any())
            } returns 0
        }

        whenn()
        val result = fixture.sut(userId, "John", "Doe", "john@doe.com", null, null, Instant.fromEpochMilliseconds(1000))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.clientDataSource.updateIntegratedClients(userId, "John", "Doe", "john@doe.com", any(), any(), any())
        }
        coVerify(exactly = 1) {
            fixture.employeeDataSource.updateIntegratedEmployees(userId, "John", "Doe", "john@doe.com", any(), any())
        }
    }

    @Test
    fun `should delete the detached clients holding the new email before syncing and then announce the link`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val updatedAt = Instant.fromEpochMilliseconds(1000)
        val merge = ClientMerge.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.findClientMergesForUser(userId, "john@doe.com", updatedAt) } returns
                listOf(merge)
            coEvery {
                clientDataSource.updateIntegratedClients(userId, any(), any(), any(), any(), any(), any())
            } returns emptyList()
            coEvery { employeeDataSource.updateIntegratedEmployees(userId, any(), any(), any(), any(), any()) } returns
                0
        }

        whenn()
        val result = fixture.sut(userId, "John", "Doe", "john@doe.com", "+1555", null, updatedAt)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.clientDataSource.deleteClients(listOf(merge.fromClientId))
            fixture.clientDataSource.updateIntegratedClients(
                userId,
                "John",
                "Doe",
                "john@doe.com",
                "+1555",
                null,
                updatedAt,
            )
            fixture.eventProducer.send(
                match<BusinessEvent.ClientLinked> {
                    it.businessId == merge.businessId && it.clientId == merge.toClientId && it.userId == userId &&
                        it.mergedClientIds == listOf(merge.fromClientId)
                },
                any(),
            )
        }
    }

    @Test
    fun `should shred the keys of the clients merged away inside the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val updatedAt = Instant.fromEpochMilliseconds(1000)
        val merges = listOf(ClientMerge.stub(), ClientMerge.stub())
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.findClientMergesForUser(userId, any(), updatedAt) } returns merges
            coEvery {
                clientDataSource.updateIntegratedClients(userId, any(), any(), any(), any(), any(), any())
            } returns emptyList()
            coEvery { employeeDataSource.updateIntegratedEmployees(userId, any(), any(), any(), any(), any()) } returns
                0
        }

        whenn()
        fixture.sut(userId, "John", "Doe", "john@doe.com", "+1555", null, updatedAt)

        then()
        assertEquals(merges.map { it.fromClientId }.toSet(), fixture.subjectKeys.shreddedInTransaction)
    }

    @Test
    fun `should delete every client merged away at once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val updatedAt = Instant.fromEpochMilliseconds(1000)
        val merges = listOf(ClientMerge.stub(), ClientMerge.stub())
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.findClientMergesForUser(userId, any(), updatedAt) } returns merges
            coEvery {
                clientDataSource.updateIntegratedClients(userId, any(), any(), any(), any(), any(), any())
            } returns emptyList()
            coEvery { employeeDataSource.updateIntegratedEmployees(userId, any(), any(), any(), any(), any()) } returns
                0
        }

        whenn()
        fixture.sut(userId, "John", "Doe", "john@doe.com", "+1555", null, updatedAt)

        then()
        coVerify(exactly = 1) { fixture.clientDataSource.deleteClients(merges.map { it.fromClientId }) }
    }

    @Test
    fun `should announce one link per kept client, listing every duplicate merged into it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val updatedAt = Instant.fromEpochMilliseconds(1000)
        val kept = ClientMerge.stub()
        val sameKept = ClientMerge.stub(businessId = kept.businessId, toClientId = kept.toClientId)
        val elsewhere = ClientMerge.stub()
        val linked = mutableListOf<BusinessEvent.ClientLinked>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.findClientMergesForUser(userId, any(), updatedAt) } returns
                listOf(kept, sameKept, elsewhere)
            coEvery { eventProducer.send(capture(linked), any()) } returns Unit
            coEvery {
                clientDataSource.updateIntegratedClients(userId, any(), any(), any(), any(), any(), any())
            } returns emptyList()
            coEvery { employeeDataSource.updateIntegratedEmployees(userId, any(), any(), any(), any(), any()) } returns
                0
        }

        whenn()
        fixture.sut(userId, "John", "Doe", "john@doe.com", "+1555", null, updatedAt)

        then()
        assertEquals(
            setOf(
                Triple(kept.businessId, kept.toClientId, listOf(kept.fromClientId, sameKept.fromClientId)),
                Triple(elsewhere.businessId, elsewhere.toClientId, listOf(elsewhere.fromClientId)),
            ),
            linked.map { Triple(it.businessId, it.clientId, it.mergedClientIds) }.toSet(),
        )
    }

    @Test
    fun `should not publish a merge when no detached client holds the new email`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery {
                clientDataSource.updateIntegratedClients(userId, any(), any(), any(), any(), any(), any())
            } returns emptyList()
            coEvery { employeeDataSource.updateIntegratedEmployees(userId, any(), any(), any(), any(), any()) } returns
                0
        }

        whenn()
        fixture.sut(userId, "John", "Doe", "john@doe.com", "+1555", null, Instant.fromEpochMilliseconds(1000))

        then()
        coVerify(exactly = 0) { fixture.clientDataSource.deleteClients(match { it.isNotEmpty() }) }
        coVerify(exactly = 0) { fixture.eventProducer.send(any<BusinessEvent.ClientLinked>(), any()) }
    }

    @Test
    fun `should announce every client of the user whose details changed, with the new details`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val changes = List(2) {
            ClientDetailsChange.stub(
                client = Client.Integrated.stub(userId = userId, detailsUpdatedAt = Instant.fromEpochMilliseconds(5)),
            )
        }
        val sent = mutableListOf<BusinessEvent.ClientUpdated>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { eventProducer.send(capture(sent), any()) } coAnswers {
                assertTrue(transactionManager.isInTransaction())
            }
            coEvery {
                clientDataSource.updateIntegratedClients(userId, any(), any(), any(), any(), any(), any())
            } returns changes
            coEvery { employeeDataSource.updateIntegratedEmployees(userId, any(), any(), any(), any(), any()) } returns
                0
        }

        whenn()
        fixture.sut(userId, "John", "Doe", "john@doe.com", "+1555", null, Instant.fromEpochMilliseconds(1000))

        then()
        assertEquals(
            changes.map { Triple(it.businessId, it.client.id, ClientDetails.of(it.client)) },
            sent.map { Triple(it.businessId, it.clientId, it.details) },
        )
        assertTrue(sent.all { it.userId == userId })
    }

    @Test
    fun `should carry the kept client's new details in its link instead of a separate update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val updatedAt = Instant.fromEpochMilliseconds(1000)
        val merge = ClientMerge.stub()
        val kept = Client.Integrated.stub(
            id = merge.toClientId,
            userId = userId,
            detailsUpdatedAt = Instant.fromEpochMilliseconds(5),
        )
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.findClientMergesForUser(userId, any(), updatedAt) } returns listOf(merge)
            coEvery {
                clientDataSource.updateIntegratedClients(userId, any(), any(), any(), any(), any(), any())
            } returns listOf(ClientDetailsChange(merge.businessId, kept))
            coEvery { employeeDataSource.updateIntegratedEmployees(userId, any(), any(), any(), any(), any()) } returns
                0
        }

        whenn()
        fixture.sut(userId, "John", "Doe", "john@doe.com", "+1555", null, updatedAt)

        then()
        coVerify(exactly = 1) {
            fixture.eventProducer.send(
                match<BusinessEvent.ClientLinked> { it.clientId == kept.id && it.details == ClientDetails.of(kept) },
                any(),
            )
        }
        coVerify(exactly = 0) { fixture.eventProducer.send(any<BusinessEvent.ClientUpdated>(), any()) }
    }

    @Test
    fun `should not announce any client update when no client's details changed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery {
                clientDataSource.updateIntegratedClients(userId, any(), any(), any(), any(), any(), any())
            } returns emptyList()
            coEvery { employeeDataSource.updateIntegratedEmployees(userId, any(), any(), any(), any(), any()) } returns
                1
        }

        whenn()
        fixture.sut(userId, "John", "Doe", "john@doe.com", null, "john_doe", Instant.fromEpochMilliseconds(1000))

        then()
        coVerify(exactly = 0) { fixture.eventProducer.send(any<BusinessEvent.ClientUpdated>(), any()) }
    }

    @Test
    fun `should suspend the kept client only where a merged duplicate was suspended`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val suspendedAt = Instant.fromEpochMilliseconds(500)
        val suspendedMerge = ClientMerge.stub(fromClientSuspendedAt = suspendedAt)
        val activeMerge = ClientMerge.stub(fromClientSuspendedAt = null)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.findClientMergesForUser(userId, any(), any()) } returns
                listOf(suspendedMerge, activeMerge)
            coEvery {
                clientDataSource.updateIntegratedClients(userId, any(), any(), any(), any(), any(), any())
            } returns emptyList()
            coEvery { employeeDataSource.updateIntegratedEmployees(userId, any(), any(), any(), any(), any()) } returns
                0
        }

        whenn()
        fixture.sut(userId, "John", "Doe", "john@doe.com", null, null, Instant.fromEpochMilliseconds(1000))

        then()
        coVerify(exactly = 1) {
            fixture.clientDataSource.suspendClients(mapOf(suspendedMerge.toClientId to suspendedAt))
        }
    }
}
