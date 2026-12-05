package com.bookk.business.domain.impl.operation.client

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.operation.GetClient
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

internal class GetClientImplTest {

    private class SutFixture {
        val requestUserId = Uuid.random()
        val businessId = Uuid.random()
        val clientDataSource = mockk<ClientDataSource>()
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = GetClientImpl(clientDataSource, businessPermissionDataSource, transactionManager)

        fun grantPermission(permission: ResourcePermission) {
            coEvery {
                businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.CLIENTS)
            } returns
                permission
        }
    }

    @Test
    fun `should return the client of the business to a caller who can view clients`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val client = Client.Integrated.stub()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission(view = true, update = false, delete = false))
            coEvery { clientDataSource.getClientById(businessId, client.id) } returns client
        }

        whenn()
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, client.id)

        then()
        val found = result.getOrThrow()
        assertEquals(client.id, found.id)
        assertEquals(client.userId, found.userId)
        assertEquals(client.name, found.name)
    }

    @Test
    fun `should return not found when the business has no such client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val id = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission.FULL)
            coEvery { clientDataSource.getClientById(businessId, id) } returns null
        }

        whenn()
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, id)

        then()
        assertTrue(result.exceptionOrNull() is GetClient.Error.NotFound)
        coVerify(exactly = 1) { fixture.clientDataSource.getClientById(fixture.businessId, id) }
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
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, Uuid.random())

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.clientDataSource.getClientById(any(), any()) }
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
        val result = fixture.sut(fixture.requestUserId, fixture.businessId, Uuid.random())

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
        coVerify(exactly = 0) { fixture.clientDataSource.getClientById(any(), any()) }
    }
}
