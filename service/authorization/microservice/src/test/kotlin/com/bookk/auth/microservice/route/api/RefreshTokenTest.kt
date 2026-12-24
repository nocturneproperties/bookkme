package com.bookk.auth.microservice.route.api

import com.bookk.auth.domain.api.error.AuthErrorCodes
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.auth.domain.api.token.operation.GenerateAuthToken
import com.bookk.auth.domain.api.token.operation.RefreshToken
import com.bookk.auth.microservice.route.AuthRouting
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.cookie
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

internal class RefreshTokenTest {

    @Test
    fun `should return a new token pair for the refresh token in the authorization header`() = routeTest {
        given()
        val useCase: RefreshToken = mockk()
        val tokens = AuthTokens(accessToken = "access", refreshToken = "refresh")
        coEvery { useCase.invoke("old-refresh") } returns Result.success(tokens)
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { postRefreshToken() })

        whenn()
        val response = createTestClient().post(AuthRouting.Api.Auth.Refresh()) {
            header(HttpHeaders.Authorization, "Bearer old-refresh")
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(tokens, response.body<AuthTokens>())
        assertNull(response.refreshTokenCookie())
    }

    @Test
    fun `should refresh from the cookie when no authorization header is sent and rotate the cookie`() = routeTest {
        given()
        val useCase: RefreshToken = mockk()
        val expiresAt = Clock.System.now() + 7.days
        val tokens = AuthTokens.stub(
            accessToken = "access",
            refreshToken = "new-refresh",
            refreshTokenExpiresAt = expiresAt,
        )
        coEvery { useCase.invoke("old-refresh") } returns Result.success(tokens)
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { postRefreshToken() })

        whenn()
        val response = createTestClient().post(AuthRouting.Api.Auth.Refresh()) {
            cookie(RefreshTokenCookie.NAME, "old-refresh")
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(AuthTokens(accessToken = "access", refreshToken = null), response.body<AuthTokens>())
        val cookie = requireNotNull(response.refreshTokenCookie())
        assertEquals("new-refresh", cookie.value)
        assertTrue(cookie.isLimitedToRefresh())
        assertTrue(requireNotNull(cookie.maxAge) > 0)
    }

    @Test
    fun `should refuse a reused cookie with 401 and expire the cookie`() = routeTest {
        given()
        val useCase: RefreshToken = mockk()
        coEvery { useCase.invoke("rotated-out") } returns Result.failure(GenerateAuthToken.Error.InvalidCredentials())
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { postRefreshToken() })

        whenn()
        val response = createTestClient().post(AuthRouting.Api.Auth.Refresh()) {
            cookie(RefreshTokenCookie.NAME, "rotated-out")
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals(AuthErrorCodes.INVALID_CREDENTIALS, response.body<SimpleServerError>().errorCode)
        val cookie = requireNotNull(response.refreshTokenCookie())
        assertEquals("", cookie.value)
        assertEquals(0, cookie.maxAge)
        assertTrue(cookie.isLimitedToRefresh())
    }

    @Test
    fun `should expire the cookie once the demo of the account has ended`() = routeTest {
        given()
        val useCase: RefreshToken = mockk()
        coEvery { useCase.invoke(any()) } returns Result.failure(GenerateAuthToken.Error.DemoExpired())
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { postRefreshToken() })

        whenn()
        val response = createTestClient().post(AuthRouting.Api.Auth.Refresh()) {
            cookie(RefreshTokenCookie.NAME, "demo-refresh")
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals(0, requireNotNull(response.refreshTokenCookie()).maxAge)
    }

    @Test
    fun `should keep the cookie when the refresh fails for a reason that a retry can fix`() = routeTest {
        given()
        val useCase: RefreshToken = mockk()
        coEvery { useCase.invoke(any()) } returns
            Result.failure(Error.TransactionConflict("conflict", RuntimeException("deadlock")))
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { postRefreshToken() })

        whenn()
        val response = createTestClient().post(AuthRouting.Api.Auth.Refresh()) {
            cookie(RefreshTokenCookie.NAME, "current")
        }

        then()
        assertEquals(HttpStatusCode.Conflict, response.status)
        assertNull(response.refreshTokenCookie())
    }

    @Test
    fun `should use the authorization header rather than the cookie when both are sent`() = routeTest {
        given()
        val useCase: RefreshToken = mockk()
        coEvery { useCase.invoke("header-refresh") } returns Result.success(AuthTokens.stub(refreshToken = "next"))
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { postRefreshToken() })

        whenn()
        val response = createTestClient().post(AuthRouting.Api.Auth.Refresh()) {
            header(HttpHeaders.Authorization, "Bearer header-refresh")
            cookie(RefreshTokenCookie.NAME, "cookie-refresh")
        }

        then()
        assertEquals("next", response.body<AuthTokens>().refreshToken)
        assertNull(response.refreshTokenCookie())
        coVerify(exactly = 0) { useCase.invoke("cookie-refresh") }
    }

    @Test
    fun `should answer 401 without a refresh token`() = routeTest {
        given()
        val useCase: RefreshToken = mockk()
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { postRefreshToken() })

        whenn()
        val response = createTestClient().post(AuthRouting.Api.Auth.Refresh())

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { useCase.invoke(any()) }
    }

    @Test
    fun `should answer 401 DEMO_EXPIRED once the demo of the account has ended`() = routeTest {
        given()
        val useCase: RefreshToken = mockk()
        coEvery { useCase.invoke(any()) } returns Result.failure(GenerateAuthToken.Error.DemoExpired())
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { postRefreshToken() })

        whenn()
        val response = createTestClient().post(AuthRouting.Api.Auth.Refresh()) {
            header(HttpHeaders.Authorization, "Bearer demo-refresh")
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals(AuthErrorCodes.DEMO_EXPIRED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should answer 401 INVALID_CREDENTIALS for an unknown refresh token`() = routeTest {
        given()
        val useCase: RefreshToken = mockk()
        coEvery { useCase.invoke(any()) } returns Result.failure(GenerateAuthToken.Error.InvalidCredentials())
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { postRefreshToken() })

        whenn()
        val response = createTestClient().post(AuthRouting.Api.Auth.Refresh()) {
            header(HttpHeaders.Authorization, "Bearer unknown")
        }

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals(AuthErrorCodes.INVALID_CREDENTIALS, response.body<SimpleServerError>().errorCode)
    }
}
