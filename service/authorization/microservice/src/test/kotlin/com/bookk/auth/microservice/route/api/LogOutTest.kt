package com.bookk.auth.microservice.route.api

import com.bookk.auth.domain.api.signout.operation.SignOut
import com.bookk.auth.microservice.route.AuthRouting
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.plugins.resources.delete
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class LogOutTest {

    @Test
    fun `should sign the caller's device out and expire the refresh token cookie`() = routeTest {
        given()
        val useCase: SignOut = mockk()
        val deviceId = Uuid.random()
        coEvery { useCase.invoke(deviceId) } returns Result.success(Unit)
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
            routeUnderTest = { logOut() },
        )

        whenn()
        val response = createTestClient().delete(AuthRouting.Api.Auth.SignOut())

        then()
        assertEquals(HttpStatusCode.NoContent, response.status)
        coVerify(exactly = 1) { useCase.invoke(deviceId) }
        val cookie = requireNotNull(response.refreshTokenCookie())
        assertEquals(0, cookie.maxAge)
        assertTrue(cookie.isLimitedToRefresh())
    }

    @Test
    fun `should answer 401 without touching the cookie when unauthenticated`() = routeTest {
        given()
        val useCase: SignOut = mockk()
        setupApplication(
            extension = { install(Authentication) { bearer { authenticate { null } } } },
            diModule = module { single { useCase } },
            routeUnderTest = { logOut() },
        )

        whenn()
        val response = createTestClient().delete(AuthRouting.Api.Auth.SignOut())

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertNull(response.refreshTokenCookie())
        coVerify(exactly = 0) { useCase.invoke(any()) }
    }
}
