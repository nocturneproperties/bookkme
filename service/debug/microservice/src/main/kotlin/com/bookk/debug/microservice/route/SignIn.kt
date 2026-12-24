package com.bookk.debug.microservice.route

import com.bookk.auth.domain.impl.di.AuthScope
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.fromAcceptLanguage
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.debug.microservice.route.DebugRouting.Api
import com.bookk.debug.microservice.signin.SignInWithoutPasskey
import com.bookk.debug.microservice.signin.SignInWithoutPasskeyRequest
import io.ktor.http.HttpHeaders
import io.ktor.server.request.receive
import io.ktor.server.resources.post
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.signIn() {
    /**
     * Sign in without a passkey
     *
     * Summary: Sign in without a passkey
     * Description: Sign the device in to the account with this email, or create the account when there is none, without a passkey or an email code. An existing account needs only email and deviceInfo. A new one is named after the part of the email before the at sign when name is left out, and acceptedDocuments must name the version in effect of every published legal document (GET /api/user/legal). Device language comes from Accept-Language. This service runs only in development.
     * Tag: debug
     * Body: application/x-protobuf [com.bookk.debug.microservice.signin.SignInWithoutPasskeyRequest] Email, device and the details of a new account
     * Response: 200 application/x-protobuf [com.bookk.auth.domain.api.token.entity.AuthTokens] Authentication tokens
     * Response: 400 application/x-protobuf The body is missing email or deviceInfo
     * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Sign in errors<br>INVALID_EMAIL_FORMAT (2) Invalid email format<br>EMAIL_DOMAIN_UNSUPPORTED (17) A new account can't use a placeholder address<br>LEGAL_DOCUMENT_VERSION_UNKNOWN (100003) Legal document version is not published<br>LEGAL_DOCUMENTS_NOT_ACCEPTED (100004) Every legal document in effect must be accepted
     * See: docs/operations/debug/sign-in.md
     */
    post<Api.SignIn> {
        val request = call.receive<SignInWithoutPasskeyRequest>()
        val language = Language.fromAcceptLanguage(call.request.headers[HttpHeaders.AcceptLanguage])
        val signInWithoutPasskey by application.injectScoped<SignInWithoutPasskey>(AuthScope)
        call.respondWith(signInWithoutPasskey(request, language))
    }
}
