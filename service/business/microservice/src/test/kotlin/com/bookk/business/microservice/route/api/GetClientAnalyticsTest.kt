package com.bookk.business.microservice.route.api

import com.bookk.business.domain.api.client.entity.ClientAnalytics
import com.bookk.business.domain.api.client.operation.GetClientAnalytics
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
import kotlinx.datetime.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class GetClientAnalyticsTest {

    private val from = LocalDate(2026, 11, 1)
    private val to = LocalDate(2026, 11, 30)

    private fun ApplicationTestBuilder.serve(useCase: GetClientAnalytics, userId: Uuid?) {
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
            routeUnderTest = { clientAnalytics() },
        )
    }

    private fun analyticsOf(businessId: Uuid): Api.ClientAnalytics {
        return Api.ClientAnalytics(businessId = businessId, from = from, to = to)
    }

    @Test
    fun `should return the client counts of the period`() = routeTest {
        given()
        val useCase: GetClientAnalytics = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val counts = ClientAnalytics.stub(newOnline = 4, newByTeam = 2, withAccount = 31, withoutAccount = 12)
        coEvery { useCase.invoke(userId, businessId, from, to) } returns Result.success(counts)
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(analyticsOf(businessId))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(counts, response.body<ClientAnalytics>())
    }

    @Test
    fun `should return unprocessable entity for an invalid range`() = routeTest {
        given()
        val useCase: GetClientAnalytics = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, from, to) } returns
            Result.failure(GetClientAnalytics.Error.RangeInvalid())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(analyticsOf(businessId))

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(
            BusinessErrorCodes.BUSINESS_ANALYTICS_RANGE_INVALID,
            response.body<SimpleServerError>().errorCode,
        )
    }

    @Test
    fun `should return forbidden for a caller who is not the owner`() = routeTest {
        given()
        val useCase: GetClientAnalytics = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, from, to) } returns
            Result.failure(GetClientAnalytics.Error.AccessDenied())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(analyticsOf(businessId))

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(
            BusinessErrorCodes.BUSINESS_ANALYTICS_ACCESS_DENIED,
            response.body<SimpleServerError>().errorCode,
        )
    }

    @Test
    fun `should return not found for a business that does not exist`() = routeTest {
        given()
        val useCase: GetClientAnalytics = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, from, to) } returns Result.failure(Error.NotFound())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(analyticsOf(businessId))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return unauthorized without a signed-in caller`() = routeTest {
        given()
        val useCase: GetClientAnalytics = mockk()
        serve(useCase, userId = null)

        whenn()
        val response = createTestClient().get(analyticsOf(Uuid.random()))

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
