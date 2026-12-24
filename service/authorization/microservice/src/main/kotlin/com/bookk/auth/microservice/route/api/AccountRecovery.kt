package com.bookk.auth.microservice.route.api

import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryFinishRequest
import com.bookk.auth.domain.api.recovery.operation.FinishAccountRecovery
import com.bookk.auth.domain.api.recovery.operation.GetAccountRecoveryChallenge
import com.bookk.auth.domain.api.recovery.operation.StartAccountRecovery
import com.bookk.auth.domain.impl.di.AuthScope
import com.bookk.auth.microservice.route.AuthRouting.Api
import com.bookk.auth.microservice.route.api.model.AccountRecoveryStartRequest
import com.bookk.auth.microservice.route.api.model.EmailConfirmation
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.fromAcceptLanguage
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import io.ktor.http.HttpHeaders
import io.ktor.server.request.receive
import io.ktor.server.resources.post
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.accountRecovery() {
    /**
     * Request a code to recover an account
     *
     * Summary: Request a code to recover an account
     * Description: Start getting back into an account whose passkeys are lost. A 6-digit code, valid for 10 minutes, is emailed only when support has opened recovery for the account with this address, written in the language of Accept-Language. The answer is the same whether or not the account exists, recovery is open or the address can receive email, so the client tells the user to contact support when no email arrives. Only the newest code works.
     * Tag: auth
     * Body: application/x-protobuf [com.bookk.auth.microservice.route.api.model.AccountRecoveryStartRequest] The account's email address
     * Response: 200 application/x-protobuf [library.email.EmailVerificationStarted] The verification to continue with
     * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Recovery errors<br>INVALID_EMAIL_FORMAT (2) Invalid email format<br>EMAIL_DOMAIN_UNSUPPORTED (17) Email addresses on this domain are not supported
     * Response: 429 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Code sending limit<br>EMAIL_CODE_RESEND_TOO_SOON (910004) A code was requested for this address too recently
     * See: docs/operations/authorization/start-account-recovery.md
     */
    post<Api.Auth.Recovery.Start> {
        val body = call.receive<AccountRecoveryStartRequest>()
        val language = Language.fromAcceptLanguage(call.request.headers[HttpHeaders.AcceptLanguage])
        val startAccountRecovery by application.injectScoped<StartAccountRecovery>(AuthScope)

        call.respondWith(startAccountRecovery(body.email, language))
    }
    /**
     * Get the passkey challenge of a recovery
     *
     * Summary: Get the passkey challenge of a recovery
     * Description: Check the emailed code and return the options to create a new passkey for the existing account, valid for 10 minutes. A code for an unknown account or one whose recovery is closed is answered like a wrong code. A code works once, so a new one is needed when the challenge expires.
     * Tag: auth
     * Body: application/x-protobuf [com.bookk.auth.microservice.route.api.model.EmailConfirmation] The verification and its code
     * Response: 200 application/x-protobuf [com.bookk.auth.domain.api.registration.entity.RegistrationChallengeResponse] Passkey creation challenge
     * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Recovery code errors<br>EMAIL_CODE_INVALID (910001) The code is wrong<br>EMAIL_CODE_EXPIRED (910002) The code has expired or was already used, request a new one<br>EMAIL_CODE_ATTEMPTS_EXCEEDED (910003) Too many wrong codes, request a new one<br>UNABLE_TO_GENERATE_REGISTRATION_CHALLENGE (10) Unable to provide registration challenge
     * See: docs/operations/authorization/get-account-recovery-challenge.md
     */
    post<Api.Auth.Recovery.Challenge> {
        val body = call.receive<EmailConfirmation>()
        val getChallenge by application.injectScoped<GetAccountRecoveryChallenge>(AuthScope)

        call.respondWith(getChallenge(body.verificationId, body.code))
    }
    /**
     * Finish a recovery with the new passkey
     *
     * Summary: Finish a recovery with the new passkey
     * Description: Verify the new passkey, add it to the account and sign this device in, as on sign-in. The account's earlier passkeys stay, also when there are already 10 of them, and its other devices stay signed in. Recovery closes, so it works once each time support opens it. The user is told by email and push that a passkey was added this way. With cookieSession set, the refresh token comes back only in the __Secure-refresh_token cookie, as on sign-in.
     * Tag: auth
     * Body: application/x-protobuf [com.bookk.auth.domain.api.recovery.entity.AccountRecoveryFinishRequest] The new passkey and this device
     * Response: 200 application/x-protobuf [com.bookk.auth.domain.api.token.entity.AuthTokens] Authentication tokens
     * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Recovery errors<br>ACCOUNT_RECOVERY_NOT_OPEN (31) Recovery expired, was already used or was opened again since the code, start over or contact support<br>CHALLENGE_WINDOW_EXPIRED (6) Challenge window expired<br>VERIFICATION_FAILED (4) Passkey verification failed
     * See: docs/operations/authorization/finish-account-recovery.md
     */
    post<Api.Auth.Recovery.Finish> {
        val request = call.receive<AccountRecoveryFinishRequest>()
        val language = Language.fromAcceptLanguage(call.request.headers[HttpHeaders.AcceptLanguage])
        val finishAccountRecovery by application.injectScoped<FinishAccountRecovery>(AuthScope)

        call.respondWithSession(finishAccountRecovery(request, language), request.cookieSession)
    }
}
