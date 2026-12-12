package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.ClientContact
import com.bookk.appointments.domain.api.operation.DeleteClientAppointmentData
import com.bookk.appointments.domain.api.operation.DeleteUserAppointmentData
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.appointments.domain.datasource.DeletedClientDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import library.encryption.test.ShredRecordingSubjectKeys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class LinkClientUserTest {

    private class SutFixture {
        val deletedUserDataSource = mockk<DeletedUserDataSource>()
        val appointmentDataSource = mockk<AppointmentDataSource>()
        val appointmentRequestDataSource = mockk<AppointmentRequestDataSource>()
        val statsDataSource = mockk<ClientAppointmentStatsDataSource>(relaxUnitFun = true)
        val deleteUserAppointmentData = mockk<DeleteUserAppointmentData>()
        val deletedClientDataSource = mockk<DeletedClientDataSource>()
        val deleteClientAppointmentData = mockk<DeleteClientAppointmentData>()
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>(relaxUnitFun = true)
        val transactionManager = mockk<TransactionManager>()
        val writesInTransaction = mutableListOf<Boolean>()
        val subjectKeys = ShredRecordingSubjectKeys(transactionManager::isInTransaction)
        val sut = LinkClientUser(
            deletedUserDataSource,
            appointmentDataSource,
            appointmentRequestDataSource,
            statsDataSource,
            deleteUserAppointmentData,
            deletedClientDataSource,
            deleteClientAppointmentData,
            subscriptionDataSource,
            subjectKeys,
            transactionManager,
        )

        fun stubLink(
            businessId: Uuid,
            clientId: Uuid,
            userId: Uuid,
            userDeleted: Boolean,
            clientDeleted: Boolean = false,
            moved: Boolean = false,
        ) {
            transactionManager.mockTransaction()
            coEvery { deletedUserDataSource.isDeletedForShare(userId) } returns userDeleted
            coEvery { deletedClientDataSource.isDeletedForShare(businessId, clientId) } returns clientDeleted
            coEvery { deleteClientAppointmentData(businessId, clientId) } returns Result.success(Unit)
            coEvery { appointmentDataSource.reassignClients(businessId, any(), clientId) } returns moved
            coEvery { appointmentRequestDataSource.reassignClients(businessId, any(), clientId) } returns Unit
            coEvery { appointmentDataSource.linkClientUser(businessId, clientId, userId) } coAnswers {
                writesInTransaction += transactionManager.isInTransaction()
            }
            coEvery { appointmentRequestDataSource.linkClientUser(businessId, clientId, userId) } coAnswers {
                writesInTransaction += transactionManager.isInTransaction()
            }
            coEvery { deleteUserAppointmentData(userId) } returns Result.success(Unit)
            coEvery { appointmentDataSource.updateClientContact(businessId, clientId, any()) } returns Unit
            coEvery { appointmentRequestDataSource.updateClientContact(businessId, clientId, any()) } returns Unit
        }
    }

    @Test
    fun `should give the client's appointments and requests the linked account in one transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false)

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = emptyList(), contact = null)

        then()
        assertTrue(result.isSuccess)
        assertEquals(listOf(true, true), fixture.writesInTransaction)
        coVerify(exactly = 0) { fixture.deleteUserAppointmentData(any()) }
    }

    @Test
    fun `should check whether the account was deleted before linking anything`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false)

        whenn()
        fixture.sut(businessId, clientId, userId, mergedClientIds = emptyList(), contact = null)

        then()
        coVerifyOrder {
            fixture.deletedUserDataSource.isDeletedForShare(userId)
            fixture.appointmentDataSource.linkClientUser(businessId, clientId, userId)
        }
    }

    @Test
    fun `should move the merged duplicates' rows onto the kept client before linking them all`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        val first = Uuid.random()
        val second = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false)

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = listOf(first, second), contact = null)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.deletedUserDataSource.isDeletedForShare(userId)
            fixture.appointmentDataSource.reassignClients(businessId, listOf(first, second), clientId)
            fixture.appointmentRequestDataSource.reassignClients(businessId, listOf(first, second), clientId)
            fixture.appointmentDataSource.linkClientUser(businessId, clientId, userId)
            fixture.appointmentRequestDataSource.linkClientUser(businessId, clientId, userId)
        }
    }

    @Test
    fun `should erase the newly linked rows when the account was already deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = true)

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = emptyList(), contact = null)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.appointmentDataSource.linkClientUser(businessId, clientId, userId)
            fixture.appointmentRequestDataSource.linkClientUser(businessId, clientId, userId)
            fixture.deleteUserAppointmentData(userId)
        }
    }

    @Test
    fun `should fail so the event is retried when erasing the linked rows fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = true)
        coEvery { fixture.deleteUserAppointmentData(userId) } returns
            Result.failure(IllegalStateException("database down"))

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = emptyList(), contact = null)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should check whether the client was deleted before linking anything`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false)

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = listOf(Uuid.random()), contact = null)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.deletedUserDataSource.isDeletedForShare(userId)
            fixture.deletedClientDataSource.isDeletedForShare(businessId, clientId)
            fixture.appointmentDataSource.reassignClients(businessId, any(), clientId)
            fixture.appointmentDataSource.linkClientUser(businessId, clientId, userId)
        }
        coVerify(exactly = 0) { fixture.deleteClientAppointmentData(any(), any()) }
    }

    @Test
    fun `should erase the moved and linked rows when the business already deleted the client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        val merged = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false, clientDeleted = true)

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = listOf(merged), contact = null)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.appointmentDataSource.reassignClients(businessId, listOf(merged), clientId)
            fixture.appointmentDataSource.linkClientUser(businessId, clientId, userId)
            fixture.appointmentRequestDataSource.linkClientUser(businessId, clientId, userId)
            fixture.deleteClientAppointmentData(businessId, clientId)
        }
        coVerify(exactly = 0) { fixture.deleteUserAppointmentData(any()) }
    }

    @Test
    fun `should fail so the event is retried when erasing a deleted client's rows fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false, clientDeleted = true)
        coEvery { fixture.deleteClientAppointmentData(businessId, clientId) } returns
            Result.failure(IllegalStateException("database down"))

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = emptyList(), contact = null)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should shred the keys of the clients merged into the linked client in the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        val mergedClientIds = listOf(Uuid.random(), Uuid.random())
        fixture.stubLink(businessId, clientId, userId, userDeleted = false)

        whenn()
        fixture.sut(businessId, clientId, userId, mergedClientIds, contact = null)

        then()
        assertEquals(mergedClientIds.toSet(), fixture.subjectKeys.shreddedInTransaction)
    }

    @Test
    fun `should move the merged clients' appointment counts onto the linked client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        val merged = listOf(Uuid.random(), Uuid.random())
        fixture.stubLink(businessId, clientId, userId, userDeleted = false)

        whenn()
        fixture.sut(businessId, clientId, userId, mergedClientIds = merged, contact = null)

        then()
        coVerifyOrder {
            fixture.appointmentDataSource.reassignClients(businessId, merged, clientId)
            fixture.statsDataSource.mergeClients(businessId, merged, clientId)
        }
    }

    @Test
    fun `should mark the business's visits rewritten when merging moved appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false, moved = true)

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = listOf(Uuid.random()), contact = null)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.subscriptionDataSource.markVisitsRewritten(businessId) }
    }

    @Test
    fun `should leave the visits unmarked when the merged clients had no appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false, moved = false)

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = listOf(Uuid.random()), contact = null)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.subscriptionDataSource.markVisitsRewritten(any()) }
    }

    @Test
    fun `should leave the visits unmarked when only linking an account without a merge`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false)

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = emptyList(), contact = null)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.subscriptionDataSource.markVisitsRewritten(any()) }
    }

    @Test
    fun `should give every row of the linked client its current details after moving and linking`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        val merged = listOf(Uuid.random())
        val contact = ClientContact.stub()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false)

        whenn()
        val result = fixture.sut(businessId, clientId, userId, mergedClientIds = merged, contact = contact)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.appointmentDataSource.reassignClients(businessId, merged, clientId)
            fixture.appointmentRequestDataSource.reassignClients(businessId, merged, clientId)
            fixture.appointmentDataSource.linkClientUser(businessId, clientId, userId)
            fixture.appointmentRequestDataSource.linkClientUser(businessId, clientId, userId)
            fixture.appointmentDataSource.updateClientContact(businessId, clientId, contact)
            fixture.appointmentRequestDataSource.updateClientContact(businessId, clientId, contact)
        }
    }

    @Test
    fun `should write no details for an account deleted before the link arrived`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = true)

        whenn()
        fixture.sut(businessId, clientId, userId, mergedClientIds = emptyList(), contact = ClientContact.stub())

        then()
        coVerify(exactly = 0) { fixture.appointmentDataSource.updateClientContact(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentRequestDataSource.updateClientContact(any(), any(), any()) }
    }

    @Test
    fun `should write no details for a client the business deleted before the link arrived`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false, clientDeleted = true)

        whenn()
        fixture.sut(businessId, clientId, userId, mergedClientIds = emptyList(), contact = ClientContact.stub())

        then()
        coVerify(exactly = 0) { fixture.appointmentDataSource.updateClientContact(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentRequestDataSource.updateClientContact(any(), any(), any()) }
    }

    @Test
    fun `should leave the details alone when the link carries none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        fixture.stubLink(businessId, clientId, userId, userDeleted = false)

        whenn()
        fixture.sut(businessId, clientId, userId, mergedClientIds = listOf(Uuid.random()), contact = null)

        then()
        coVerify(exactly = 0) { fixture.appointmentDataSource.updateClientContact(any(), any(), any()) }
    }
}
