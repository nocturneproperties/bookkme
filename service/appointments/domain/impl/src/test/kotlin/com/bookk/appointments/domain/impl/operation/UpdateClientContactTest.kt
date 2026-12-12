package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.ClientContact
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class UpdateClientContactTest {

    private class SutFixture {
        val deletedUserDataSource = mockk<DeletedUserDataSource>()
        val deletedClientDataSource = mockk<DeletedClientDataSource>()
        val appointmentDataSource = mockk<AppointmentDataSource>()
        val appointmentRequestDataSource = mockk<AppointmentRequestDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val writesInTransaction = mutableListOf<Boolean>()
        val sut = UpdateClientContact(
            deletedUserDataSource,
            deletedClientDataSource,
            appointmentDataSource,
            appointmentRequestDataSource,
            transactionManager,
        )

        val businessId = Uuid.random()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        val contact = ClientContact.stub()

        fun stubUpdate(userDeleted: Boolean = false, clientDeleted: Boolean = false) {
            transactionManager.mockTransaction()
            coEvery { deletedUserDataSource.isDeletedForShare(userId) } returns userDeleted
            coEvery { deletedClientDataSource.isDeletedForShare(businessId, clientId) } returns clientDeleted
            coEvery { appointmentDataSource.updateClientContact(businessId, clientId, contact) } coAnswers {
                writesInTransaction += transactionManager.isInTransaction()
            }
            coEvery { appointmentRequestDataSource.updateClientContact(businessId, clientId, contact) } coAnswers {
                writesInTransaction += transactionManager.isInTransaction()
            }
        }
    }

    @Test
    fun `should give the client's appointments and requests the new details in one transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.stubUpdate()

        whenn()
        val result = fixture.sut(fixture.businessId, fixture.clientId, fixture.userId, fixture.contact)

        then()
        assertTrue(result.isSuccess)
        assertEquals(listOf(true, true), fixture.writesInTransaction)
    }

    @Test
    fun `should read both tombstones under a shared lock before writing anything`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.stubUpdate()

        whenn()
        fixture.sut(fixture.businessId, fixture.clientId, fixture.userId, fixture.contact)

        then()
        coVerifyOrder {
            fixture.deletedUserDataSource.isDeletedForShare(fixture.userId)
            fixture.deletedClientDataSource.isDeletedForShare(fixture.businessId, fixture.clientId)
            fixture.appointmentDataSource.updateClientContact(fixture.businessId, fixture.clientId, fixture.contact)
            fixture.appointmentRequestDataSource.updateClientContact(
                fixture.businessId,
                fixture.clientId,
                fixture.contact,
            )
        }
    }

    @Test
    fun `should bring back no details of an account deleted before the update arrived`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.stubUpdate(userDeleted = true)

        whenn()
        val result = fixture.sut(fixture.businessId, fixture.clientId, fixture.userId, fixture.contact)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.appointmentDataSource.updateClientContact(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentRequestDataSource.updateClientContact(any(), any(), any()) }
    }

    @Test
    fun `should bring back no details of a client the business deleted before the update arrived`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.stubUpdate(clientDeleted = true)

        whenn()
        val result = fixture.sut(fixture.businessId, fixture.clientId, fixture.userId, fixture.contact)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.appointmentDataSource.updateClientContact(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.appointmentRequestDataSource.updateClientContact(any(), any(), any()) }
    }

    @Test
    fun `should check only the client tombstone for a client without an account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.stubUpdate()

        whenn()
        val result = fixture.sut(fixture.businessId, fixture.clientId, userId = null, fixture.contact)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.deletedUserDataSource.isDeletedForShare(any()) }
        coVerify(exactly = 1) {
            fixture.appointmentDataSource.updateClientContact(fixture.businessId, fixture.clientId, fixture.contact)
        }
    }

    @Test
    fun `should fail so the event is retried when a write fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.stubUpdate()
        coEvery { fixture.appointmentRequestDataSource.updateClientContact(any(), any(), any()) } throws
            IllegalStateException("database down")

        whenn()
        val result = fixture.sut(fixture.businessId, fixture.clientId, fixture.userId, fixture.contact)

        then()
        assertTrue(result.isFailure)
    }
}
