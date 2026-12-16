package com.bookk.auth.microservice.route.api

import io.ktor.client.statement.HttpResponse
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.parseServerSetCookieHeader

internal fun HttpResponse.refreshTokenCookie(): Cookie? {
    return headers.getAll(HttpHeaders.SetCookie).orEmpty()
        .map { parseServerSetCookieHeader(it) }
        .singleOrNull { it.name == RefreshTokenCookie.NAME }
}

internal fun Cookie.isLimitedToRefresh(): Boolean {
    val isStrict = extensions["SameSite"] == "Strict"
    return httpOnly && secure && isStrict && path == "/api/auth/refresh" && domain == null
}
