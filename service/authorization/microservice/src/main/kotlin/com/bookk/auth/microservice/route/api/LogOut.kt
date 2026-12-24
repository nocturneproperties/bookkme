package com.bookk.auth.microservice.route.api

import com.bookk.auth.domain.api.signout.operation.SignOut
import com.bookk.auth.domain.impl.di.AuthScope
import com.bookk.auth.microservice.route.AuthRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.resources.delete
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.logOut() {
    authenticate {
        /**
         * Sign Out
         *
         * Summary: Sign Out
         * Description: Sign the calling device out, delete its web app cache key, and expire the refresh token cookie of a browser session (the request needs no cookie for that)
         * Tag: auth
         * Security: jwt
         * Response: 204 application/x-protobuf Signed out
         * See: docs/operations/authorization/sign-out.md
         */
        delete<Api.Auth.SignOut> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val signOut by application.injectScoped<SignOut>(AuthScope)
            val result = signOut(principal.deviceId).onSuccess { RefreshTokenCookie.expire(call) }

            call.respondWith(result)
        }
    }
}
