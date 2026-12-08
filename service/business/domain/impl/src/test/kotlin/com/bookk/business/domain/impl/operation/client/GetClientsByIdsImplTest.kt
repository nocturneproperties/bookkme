package com.bookk.business.domain.impl.operation.client

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.operation.GetClientsByIds
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class GetClientsByIdsImplTest {

    private class SutFixture {
        val requestUserId = Uuid.random()
        val businessId = Uuid.random()
        val clientDataSource = mockk<ClientDataSource>()
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = GetClientsByIdsImpl(clientDataSource, businessPermissionDataSource, transactionManager)

        fun grantPermission(permission: ResourcePermission) {
            coEvery {
                businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.CLIENTS)
            } returns
                permission
        }
    }

    @Test
    fun `should return the clients in the order their ids were requested`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val first = Client.Detached.stub(name = "First")
        val second = Client.Integrated.stub()
        val ids = listOf(first.id, second.id)
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission(view = true, update = false, delete = false))
            coEvery { clientDataSource.getClientsByIds(businessId, ids) } returns listOf(second, first)
        }

        whenn()
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, ids)

        then()
        assertEquals(ids, result.getOrThrow().map { it.id })
        assertEquals(listOf(first.name, second.name), result.getOrThrow().map { it.name })
    }

    @Test
    fun `should leave out ids that have no client in the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val client = Client.Detached.stub()
        val missingId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission.FULL)
            coEvery { clientDataSource.getClientsByIds(businessId, listOf(missingId, client.id)) } returns
                listOf(client)
        }

        whenn()
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, listOf(missingId, client.id))

        then()
        assertEquals(listOf(client.id), result.getOrThrow().map { it.id })
    }

    @Test
    fun `should read a client requested twice once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val client = Client.Detached.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission.FULL)
            coEvery { clientDataSource.getClientsByIds(businessId, listOf(client.id)) } returns listOf(client)
        }

        whenn()
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, listOf(client.id, client.id))

        then()
        assertEquals(listOf(client.id), result.getOrThrow().map { it.id })
    }

    @Test
    fun `should read the maximum number of ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ids = List(GetClientsByIds.MAX_IDS) { Uuid.random() }
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission.FULL)
            coEvery { clientDataSource.getClientsByIds(businessId, ids) } returns emptyList()
        }

        whenn()
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, ids)

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should return failure without opening a transaction when more ids than the maximum are requested`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val ids = List(GetClientsByIds.MAX_IDS + 1) { Uuid.random() }

            whenn()
            val result = fixture.sut(fixture.requestUserId, fixture.businessId, ids)

            then()
            assertTrue(result.exceptionOrNull() is GetClientsByIds.Error.TooManyIds)
            coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
        }

    @Test
    fun `should return an empty list without opening a transaction when no ids are requested`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, emptyList())

        then()
        assertEquals(emptyList<Any>(), result.getOrThrow())
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when the caller cannot view clients`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission(view = false, update = true, delete = true))
        }

        whenn()
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, listOf(Uuid.random()))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.clientDataSource.getClientsByIds(any(), any()) }
    }

    @Test
    fun `should return failure when the caller is a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessPermissionDataSource.getPermission(any(), any(), BusinessResource.CLIENTS) } throws
                EmployeeAccessSuspended()
        }

        whenn()
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, listOf(Uuid.random()))

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
        coVerify(exactly = 0) { fixture.clientDataSource.getClientsByIds(any(), any()) }
    }
}
