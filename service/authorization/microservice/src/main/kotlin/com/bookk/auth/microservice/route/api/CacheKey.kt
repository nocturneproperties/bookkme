package com.bookk.auth.microservice.route.api

import com.bookk.auth.domain.api.cachekey.operation.GetCacheKey
import com.bookk.auth.domain.impl.di.AuthScope
import com.bookk.auth.microservice.route.AuthRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.http.HttpHeaders
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.resources.get
import io.ktor.server.response.header
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.cacheKey() {
    authenticate {
        /**
         * Get the cache key of this device
         *
         * Summary: Get the cache key of this device
         * Description: Return the 256-bit key the web app encrypts its local cache with, created on the first request of a signed-in device and the same on every later one. Each device has its own key, deleted when the device signs out, when a reused refresh token signs it out, when it is deleted after 30 days without a sign-in, and with the account, so a copy of the browser's storage can't be opened afterwards. Keep it in memory only and ask for it again after every launch. The response must not be cached.
         * Tag: auth
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.auth.domain.api.cachekey.entity.CacheKey] The cache key of the caller's device
         * Response: 401 application/x-protobuf Missing or invalid access token
         * Response: 404 application/x-protobuf The device has signed out since the access token was issued
         * See: docs/operations/authorization/cache-key.md
         */
        get<Api.Auth.CacheKey> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getCacheKey by application.injectScoped<GetCacheKey>(AuthScope)
            call.response.header(HttpHeaders.CacheControl, "no-store")

            call.respondWith(getCacheKey(principal.deviceId))
        }
    }
}
