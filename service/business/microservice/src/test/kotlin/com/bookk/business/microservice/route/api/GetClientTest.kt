package com.bookk.business.microservice.route.api

import com.bookk.business.domain.api.client.entity.ClientRemote
import com.bookk.business.domain.api.client.operation.GetClient
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.business.microservice.route.BusinessRouting.Api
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
import io.ktor.client.plugins.resources.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.mockk
import library.permissions.EmployeeAccessSuspended
import library.permissions.PermissionErrorCodes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetClientTest {

    private fun ApplicationTestBuilder.serve(useCase: GetClient, userId: Uuid?) {
        setupApplication(
            extension = {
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

    @Test
    fun `should return the client by id`() = routeTest {
        given()
        val useCase: GetClient = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val client = ClientRemote.stub(
            userId = Uuid.random(),
            description = "Prefers mornings",
            createdAt = Instant.fromEpochMilliseconds(1_700_000_000_000),
            telegramUsername = "alice",
        )
        coEvery { useCase.invoke(userId, businessId, client.id) } returns Result.success(client)
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Clients.Id(Api.Clients(businessId = businessId), client.id))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.body<ClientRemote>()
        assertEquals(client.id, body.id)
        assertEquals(client.userId, body.userId)
        assertEquals(client.description, body.description)
        assertEquals(client.createdAt, body.createdAt)
        assertEquals(client.telegramUsername, body.telegramUsername)
    }

    @Test
    fun `should return not found when the business has no such client`() = routeTest {
        given()
        val useCase: GetClient = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val id = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, id) } returns Result.failure(GetClient.Error.NotFound())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Clients.Id(Api.Clients(businessId = businessId), id))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_CLIENT_NOT_EXISTS, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found when the caller cannot view clients`() = routeTest {
        given()
        val useCase: GetClient = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val id = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, id) } returns Result.failure(Error.OperationNotAllowed())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Clients.Id(Api.Clients(businessId = businessId), id))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return forbidden with a distinct code when the caller is suspended`() = routeTest {
        given()
        val useCase: GetClient = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val id = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, id) } returns Result.failure(EmployeeAccessSuspended())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(Api.Clients.Id(Api.Clients(businessId = businessId), id))

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unauthorized when getting a client without authentication`() = routeTest {
        given()
        val useCase: GetClient = mockk()
        serve(useCase, userId = null)

        whenn()
        val response = createTestClient().get(Api.Clients.Id(Api.Clients(businessId = Uuid.random()), Uuid.random()))

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
