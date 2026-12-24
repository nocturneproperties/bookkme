package com.bookk.auth.microservice.route.api

import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.auth.domain.api.token.operation.GenerateAuthToken
import com.bookk.auth.microservice.route.AuthRouting.Api
import com.bookk.core.service.enity.respondWith
import io.ktor.http.Cookie
import io.ktor.http.CookieEncoding
import io.ktor.http.HttpHeaders
import io.ktor.http.renderSetCookieHeader
import io.ktor.server.application.ApplicationCall
import io.ktor.server.resources.href
import io.ktor.server.routing.RoutingCall
import kotlin.time.Clock
import kotlin.time.Instant

internal object RefreshTokenCookie {
    const val NAME = "__Secure-refresh_token"

    fun read(call: ApplicationCall): String? {
        return call.request.cookies[NAME, CookieEncoding.RAW]?.takeIf { it.isNotBlank() }
    }

    fun set(call: ApplicationCall, tokens: AuthTokens) {
        val token = requireNotNull(tokens.refreshToken)
        append(call, value = token, maxAgeSeconds = tokens.refreshTokenExpiresAt?.let(::secondsUntil))
    }

    fun expire(call: ApplicationCall) {
        append(call, value = "", maxAgeSeconds = 0)
    }

    private fun append(call: ApplicationCall, value: String, maxAgeSeconds: Int?) {
        val cookie = Cookie(
            name = NAME,
            value = value,
            encoding = CookieEncoding.RAW,
            maxAge = maxAgeSeconds,
            path = call.application.href(Api.Auth.Refresh()),
            secure = true,
            httpOnly = true,
            extensions = mapOf("SameSite" to "Strict"),
        )
        call.response.headers.append(HttpHeaders.SetCookie, renderSetCookieHeader(cookie))
    }

    private fun secondsUntil(instant: Instant): Int {
        return (instant - Clock.System.now()).inWholeSeconds.coerceAtLeast(0).toInt()
    }
}

internal suspend fun RoutingCall.respondWithSession(result: Result<AuthTokens>, cookieSession: Boolean) {
    if (!cookieSession) return respondWith(result)

    val bodyTokens = result
        .onSuccess { RefreshTokenCookie.set(this, it) }
        .map { it.withoutRefreshToken() }
    respondWith(bodyTokens)
}

internal suspend fun RoutingCall.respondWithCookieRefresh(result: Result<AuthTokens>) {
    if (result.exceptionOrNull() is GenerateAuthToken.Error) RefreshTokenCookie.expire(this)

    respondWithSession(result, cookieSession = true)
}
