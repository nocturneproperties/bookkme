package com.bookk.business.domain.impl.operation.client

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.entity.ClientUpdateModel
import com.bookk.business.domain.api.client.operation.UpdateClient
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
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
import library.permissions.ResourcePermission
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateClientImplTest {

    private val requestUserId = Uuid.random()
    private val businessId = Uuid.random()
    private val clientId = Uuid.random()

    private class SutFixture {
        val clientDataSource = mockk<ClientDataSource>()
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val sut = UpdateClientImpl(transactionManager, clientDataSource, businessPermissionDataSource, eventProducer)

        init {
            coEvery { businessPermissionDataSource.getPermission(any(), any(), BusinessResource.CLIENTS) } returns
                ResourcePermission.FULL
            coEvery { clientDataSource.getClientForUpdate(any(), any()) } returns null
        }

        fun grantPermission(permission: ResourcePermission) {
            coEvery { businessPermissionDataSource.getPermission(any(), any(), BusinessResource.CLIENTS) } returns
                permission
        }
    }

    private fun updateModel(
        id: Uuid = clientId,
        name: String? = null,
        lastName: String? = null,
        phone: String? = null,
        email: String? = null,
        description: String? = null,
        telegramUsername: String? = null,
        suspended: Boolean? = null,
    ) = ClientUpdateModel(
        id = id,
        name = name,
        lastName = lastName,
        phone = phone,
        email = email,
        description = description,
        telegramUsername = telegramUsername,
        suspended = suspended,
    )

    @Test
    fun `should update a detached client's personal info and description`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId)
        val requested =
            updateModel(
                name = "Jane",
                lastName = "Roe",
                phone = "654321",
                email = "jane@roe.com",
                description = "VIP client",
            )
        val updated = existing.copy(
            name = "Jane",
            lastName = "Roe",
            phone = "654321",
            email = "jane@roe.com",
            description = "VIP client",
        )
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } returns updated
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.isSuccess)
        assertEquals("Jane", result.getOrNull()?.name)
        assertEquals("VIP client", result.getOrNull()?.description)
    }

    @Test
    fun `should trim and truncate the description before persisting it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId)
        val tooLong = "A".repeat(Client.MAX_DESCRIPTION_LENGTH + 10)
        val truncated = tooLong.take(Client.MAX_DESCRIPTION_LENGTH)
        val requested = updateModel(description = "  $tooLong  ")
        val trimmedModel = requested.copy(description = truncated)
        val updated = existing.copy(description = truncated)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, trimmedModel) } returns updated
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.clientDataSource.updateClient(businessId, trimmedModel) }
    }

    @Test
    fun `should allow updating only the description of an integrated client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Integrated.stub(id = clientId)
        val requested = updateModel(description = "Prefers online booking")
        val updated = existing.copy(description = "Prefers online booking")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } returns updated
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.isSuccess)
        assertEquals("Prefers online booking", result.getOrNull()?.description)
    }

    @Test
    fun `should return failure when trying to change the name of an integrated client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Integrated.stub(id = clientId)
        val requested = updateModel(name = "Jane")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.PersonalInfoNotEditable)
        coVerify(exactly = 0) { fixture.clientDataSource.updateClient(any(), any()) }
    }

    @Test
    fun `should return failure when trying to change the phone of an integrated client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Integrated.stub(id = clientId)
        val requested = updateModel(phone = "999999")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.PersonalInfoNotEditable)
        coVerify(exactly = 0) { fixture.clientDataSource.updateClient(any(), any()) }
    }

    @Test
    fun `should return not found when client does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns null
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(description = "notes"))

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.NotFound)
    }

    @Test
    fun `should return not found when the client disappears between the lookup and the update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId)
        val requested = updateModel(description = "notes")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } returns null
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.NotFound)
    }

    @Test
    fun `should return validation error when updated name is too long`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(name = "A".repeat(513)))

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.ClientValidationError)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return validation error when updated phone is invalid`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(phone = "call-me-maybe"))

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.ClientValidationError)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return validation error when updated email is malformed`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(email = "not-an-email"))

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.ClientValidationError)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should allow keeping the client's own email unchanged`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId)
        val requested = updateModel(email = existing.email, description = "notes")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } returns
                existing.copy(description = "notes")
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should return error when the phone or email belongs to a different client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId)
        val requested = updateModel(email = "new@client.com")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } throws
                Error.UniqueConstraintFailed("duplicate", IllegalStateException())
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.ClientExist)
    }

    @Test
    fun `should allow keeping the client's own phone unchanged`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId)
        val requested = updateModel(phone = existing.phone, description = "notes")
        val updated = existing.copy(description = "notes")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } returns updated
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should return failure when user has read permission only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission(view = true, update = false, delete = false))
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(description = "notes"))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.clientDataSource.updateClient(any(), any()) }
    }

    @Test
    fun `should return failure when user has no permission for the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission.NONE)
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(description = "notes"))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.clientDataSource.updateClient(any(), any()) }
    }

    @Test
    fun `should assert permission against the requested business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId)
        val requested = updateModel(description = "notes")
        val updated = existing.copy(description = "notes")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } returns updated
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.CLIENTS)
        }
    }

    @Test
    fun `should set the Telegram username of a detached client without its leading at sign`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId)
        val normalized = updateModel(telegramUsername = "jane_doe")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, normalized) } returns
                existing.copy(telegramUsername = "jane_doe")
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(telegramUsername = " @jane_doe "))

        then()
        assertEquals("jane_doe", result.getOrThrow().telegramUsername)
        coVerify(exactly = 1) { fixture.clientDataSource.updateClient(businessId, normalized) }
    }

    @Test
    fun `should ask to clear the Telegram username of a detached client when a blank one is given`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId, telegramUsername = "jane_doe")
        val cleared = updateModel(telegramUsername = "")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, cleared) } returns
                existing.copy(telegramUsername = null)
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(telegramUsername = "   "))

        then()
        assertEquals(null, result.getOrThrow().telegramUsername)
        coVerify(exactly = 1) { fixture.clientDataSource.updateClient(businessId, cleared) }
    }

    @Test
    fun `should reject an invalid Telegram username before opening a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(telegramUsername = "abc"))

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.TelegramUsernameInvalid)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when trying to change the Telegram username of an integrated client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Integrated.stub(id = clientId, telegramUsername = "henry_t")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(telegramUsername = "other_name"))

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.PersonalInfoNotEditable)
        coVerify(exactly = 0) { fixture.clientDataSource.updateClient(any(), any()) }
    }

    @Test
    fun `should return failure when trying to clear the Telegram username of an integrated client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Integrated.stub(id = clientId, telegramUsername = "henry_t")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(telegramUsername = ""))

        then()
        assertTrue(result.exceptionOrNull() is UpdateClient.Error.PersonalInfoNotEditable)
        coVerify(exactly = 0) { fixture.clientDataSource.updateClient(any(), any()) }
    }

    @Test
    fun `should allow resending the own Telegram username of an integrated client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Integrated.stub(id = clientId, telegramUsername = "henry_t")
        val requested = updateModel(description = "notes", telegramUsername = "@henry_t")
        val normalized = requested.copy(telegramUsername = "henry_t")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, normalized) } returns existing
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should lock the client row before checking the caller's permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId)
        val requested = updateModel(description = "notes")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } returns existing
        }

        whenn()
        fixture.sut(requestUserId, businessId, requested)

        then()
        coVerifyOrder {
            fixture.clientDataSource.getClientForUpdate(businessId, clientId)
            fixture.businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.CLIENTS)
            fixture.clientDataSource.updateClient(businessId, requested)
        }
    }

    @Test
    fun `should announce a detached client's new details inside the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId, detailsUpdatedAt = Instant.fromEpochMilliseconds(1))
        val requested = updateModel(phone = "+380671112233")
        val updated = existing.copy(phone = "+380671112233", detailsUpdatedAt = Instant.fromEpochMilliseconds(2))
        val sent = mutableListOf<BusinessEvent.ClientUpdated>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } returns updated
            coEvery { eventProducer.send(capture(sent), any()) } coAnswers {
                assertTrue(transactionManager.isInTransaction())
            }
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.isSuccess)
        val expected = BusinessEvent.ClientUpdated(businessId, clientId, null, ClientDetails.of(updated))
        assertEquals(
            listOf(expected),
            sent.map {
                it.copy(idempotencyKey = expected.idempotencyKey, occurredAt = expected.occurredAt)
            },
        )
    }

    @Test
    fun `should not announce an edit that keeps the client's details`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val existing = Client.Detached.stub(id = clientId, detailsUpdatedAt = Instant.fromEpochMilliseconds(1))
        val requested = updateModel(description = "Prefers mornings")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
            coEvery { clientDataSource.updateClient(businessId, requested) } returns
                existing.copy(description = "Prefers mornings")
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, requested)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.eventProducer.send(any<BusinessEvent.ClientUpdated>(), any()) }
    }

    @Test
    fun `should suspend a detached or integrated client without announcing new details`() = runUnitTest {
        given()
        val requested = updateModel(suspended = true)
        val suspendedAt = Instant.fromEpochMilliseconds(1)
        val clients = listOf(
            Client.Detached.stub(id = clientId) to Client.Detached.stub(id = clientId, suspendedAt = suspendedAt),
            Uuid.random().let { userId ->
                Client.Integrated.stub(id = clientId, userId = userId) to
                    Client.Integrated.stub(id = clientId, userId = userId, suspendedAt = suspendedAt)
            },
        )

        clients.forEach { (existing, updated) ->
            val fixture = SutFixture()
            with(fixture) {
                transactionManager.mockTransaction()
                coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns existing
                coEvery { clientDataSource.updateClient(businessId, requested) } returns updated
            }

            whenn()
            val result = fixture.sut(requestUserId, businessId, requested)

            then()
            assertEquals(suspendedAt, result.getOrNull()?.suspendedAt)
            coVerify(exactly = 0) { fixture.eventProducer.send(any<BusinessEvent.ClientUpdated>(), any()) }
        }
    }

    @Test
    fun `should not suspend a client without the permission to update clients`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            grantPermission(ResourcePermission(view = true, update = false, delete = false))
            transactionManager.mockTransaction()
            coEvery { clientDataSource.getClientForUpdate(businessId, clientId) } returns
                Client.Detached.stub(id = clientId)
        }

        whenn()
        val result = fixture.sut(requestUserId, businessId, updateModel(suspended = true))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.clientDataSource.updateClient(any(), any()) }
    }
}
