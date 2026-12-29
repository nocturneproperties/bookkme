package com.bookk.business.microservice.route.api

import com.bookk.business.domain.api.client.entity.ClientRemote
import com.bookk.business.domain.api.client.operation.GetClientsByIds
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.business.microservice.route.BusinessRouting.Api
import com.bookk.business.microservice.route.api.model.ClientsByIdsRequest
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.idempotency.IdempotencyKey
import library.idempotency.IdempotencyPlugin
import library.idempotency.IdempotentResponseRepository
import library.permissions.EmployeeAccessSuspended
import library.permissions.PermissionErrorCodes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class GetClientsByIdsTest {

    private fun ApplicationTestBuilder.serve(
        useCase: GetClientsByIds,
        userId: Uuid?,
        responseRepository: IdempotentResponseRepository? = null,
    ) {
        setupApplication(
            extension = {
                responseRepository?.let { repository ->
                    install(IdempotencyPlugin) {
                        idempotentResponseRepository = repository
                        callerIdentity = { userId.toString() }
                        cleanUpWorkerEnabled = false
                    }
                }
                install(Authentication) {
                    if (userId == null) {
                        bearer { authenticate { null } }
                    } else {
                        provider {
                            authenticate { it.principal(AppPrincipal(Uuid.random(), userId, Uuid.random())) }
                        }
                    }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { clientCrud() },
        )
    }

    private fun bulk(businessId: Uuid): Api.Clients.Bulk {
        return Api.Clients.Bulk(Api.Clients(businessId = businessId))
    }

    @Test
    fun `should return the requested clients`() = routeTest {
        given()
        val useCase: GetClientsByIds = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val first = ClientRemote.stub(name = "Olena")
        val second = ClientRemote.stub(name = "Taras", userId = Uuid.random())
        coEvery { useCase.invoke(userId, businessId, listOf(first.id, second.id)) } returns
            Result.success(listOf(first, second))
        serve(useCase, userId)

        whenn()
        val response = createTestClient().post(bulk(businessId)) {
            setBody(ClientsByIdsRequest(listOf(first.id, second.id)))
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.body<List<ClientRemote>>()
        assertEquals(listOf(first.id, second.id), body.map { it.id })
        assertEquals(listOf("Olena", "Taras"), body.map { it.name })
    }

    @Test
    fun `should not store the clients in the idempotency cache`() = routeTest {
        given()
        val useCase: GetClientsByIds = mockk()
        val responseRepository: IdempotentResponseRepository = mockk(relaxed = true)
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val client = ClientRemote.stub()
        coEvery { useCase.invoke(userId, businessId, listOf(client.id)) } returns Result.success(listOf(client))
        coEvery { responseRepository.getResponseOrLock(any(), any(), any()) } returns null
        serve(useCase, userId, responseRepository)

        whenn()
        val response = createTestClient().post(bulk(businessId)) {
            header("Idempotency-Key", "key")
            setBody(ClientsByIdsRequest(listOf(client.id)))
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        coVerify(exactly = 0) { responseRepository.storeResponse(any(), any(), any(), any()) }
        coVerify(exactly = 1) { responseRepository.release(any(), IdempotencyKey("key"), any()) }
    }

    @Test
    fun `should pass a hundred client ids`() = routeTest {
        given()
        val useCase: GetClientsByIds = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val ids = List(GetClientsByIds.MAX_IDS) { Uuid.random() }
        coEvery { useCase.invoke(userId, businessId, ids) } returns Result.success(emptyList())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().post(bulk(businessId)) { setBody(ClientsByIdsRequest(ids)) }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `should return unprocessable entity for too many ids`() = routeTest {
        given()
        val useCase: GetClientsByIds = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val ids = List(GetClientsByIds.MAX_IDS + 1) { Uuid.random() }
        coEvery { useCase.invoke(userId, businessId, ids) } returns
            Result.failure(GetClientsByIds.Error.TooManyIds())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().post(bulk(businessId)) { setBody(ClientsByIdsRequest(ids)) }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_BULK_READ_TOO_LARGE, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found when the caller cannot view clients`() = routeTest {
        given()
        val useCase: GetClientsByIds = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val id = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, listOf(id)) } returns Result.failure(Error.OperationNotAllowed())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().post(bulk(businessId)) { setBody(ClientsByIdsRequest(listOf(id))) }

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return forbidden with a distinct code when the caller is suspended`() = routeTest {
        given()
        val useCase: GetClientsByIds = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val id = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, listOf(id)) } returns Result.failure(EmployeeAccessSuspended())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().post(bulk(businessId)) { setBody(ClientsByIdsRequest(listOf(id))) }

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unauthorized when reading clients without authentication`() = routeTest {
        given()
        val useCase: GetClientsByIds = mockk()
        serve(useCase, userId = null)

        whenn()
        val response = createTestClient().post(bulk(Uuid.random())) {
            setBody(ClientsByIdsRequest(listOf(Uuid.random())))
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
