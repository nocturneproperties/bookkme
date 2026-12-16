package com.bookk.auth.microservice.route.api

import com.bookk.auth.domain.api.token.operation.RefreshToken
import com.bookk.auth.domain.impl.di.AuthScope
import com.bookk.auth.microservice.route.AuthRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.resources.post
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.postRefreshToken() {
    /**
     * Refresh access token
     *
     * Summary: Refresh access token
     * Description: This request generates new access/refresh pair. A demo account's access token carries the demo claim and never outlives the demo, and its refresh is refused once the demo has ended. Without an Authorization header the refresh token is read from the __Secure-refresh_token cookie of a cookie-session sign-in; the new refresh token then goes into the cookie instead of the body, and a 401 expires the cookie. The header wins when both are sent. Browser tabs share the cookie, so refresh under a cross-tab lock, since two concurrent refreshes with one cookie sign the device out as a reused token.
     * Tag: auth
     * Header: Authorization Bearer &lt;refresh token&gt;, or none with the refresh token cookie
     * Response: 200 application/x-protobuf [com.bookk.auth.domain.api.token.entity.AuthTokens] New access/refresh pair, without refreshToken when refreshed from the cookie
     * Response: 401 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Missing or malformed refresh token, or refresh errors, which also expire the cookie<br>INVALID_CREDENTIALS (8) Invalid refresh token<br>DEMO_EXPIRED (27) The demo period of this account has ended
     * See: docs/operations/authorization/refresh-token.md
     */
    post<Api.Auth.Refresh> {
        val refreshToken by application.injectScoped<RefreshToken>(AuthScope)
        val headerToken = call.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
        if (!headerToken.isNullOrBlank()) return@post call.respondWith(refreshToken(headerToken))
        val cookieToken = RefreshTokenCookie.read(call) ?: return@post call.respond(HttpStatusCode.Unauthorized)

        call.respondWithCookieRefresh(refreshToken(cookieToken))
    }
}
