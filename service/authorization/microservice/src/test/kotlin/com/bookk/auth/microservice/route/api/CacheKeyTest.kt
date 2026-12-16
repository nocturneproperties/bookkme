package com.bookk.auth.microservice.route.api

import com.bookk.auth.domain.api.cachekey.entity.CacheKey
import com.bookk.auth.domain.api.cachekey.operation.GetCacheKey
import com.bookk.auth.microservice.route.AuthRouting
import com.bookk.core.domain.entity.Error
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class CacheKeyTest {

    private fun ApplicationTestBuilder.setupSignedIn(deviceId: Uuid, useCase: GetCacheKey) {
        setupApplication(
            extension = {
                install(Authentication) {
                    provider {
                        authenticate { context ->
                            context.principal(AppPrincipal(Uuid.random(), Uuid.random(), deviceId))
                        }
                    }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { cacheKey() },
        )
    }

    @Test
    fun `should return the cache key of the caller's device and forbid caching it`() = routeTest {
        given()
        val useCase: GetCacheKey = mockk()
        val deviceId = Uuid.random()
        val key = CacheKey.stub()
        coEvery { useCase.invoke(deviceId) } returns Result.success(key)
        setupSignedIn(deviceId, useCase)

        whenn()
        val response = createTestClient().get(AuthRouting.Api.Auth.CacheKey())

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertArrayEquals(key.key, response.body<CacheKey>().key)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
    }

    @Test
    fun `should answer 404 when the caller's device is signed out`() = routeTest {
        given()
        val useCase: GetCacheKey = mockk()
        val deviceId = Uuid.random()
        coEvery { useCase.invoke(deviceId) } returns Result.failure(Error.NotFound())
        setupSignedIn(deviceId, useCase)

        whenn()
        val response = createTestClient().get(AuthRouting.Api.Auth.CacheKey())

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should answer 401 when unauthenticated`() = routeTest {
        given()
        val useCase: GetCacheKey = mockk()
        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single { useCase } },
            routeUnderTest = { cacheKey() },
        )

        whenn()
        val response = createTestClient().get(AuthRouting.Api.Auth.CacheKey())

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { useCase.invoke(any()) }
    }
}
