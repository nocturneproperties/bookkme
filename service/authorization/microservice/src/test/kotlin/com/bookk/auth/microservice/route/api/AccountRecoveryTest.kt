package com.bookk.auth.microservice.route.api

import com.bookk.auth.domain.api.error.AuthErrorCodes
import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryFinishRequest
import com.bookk.auth.domain.api.recovery.operation.FinishAccountRecovery
import com.bookk.auth.domain.api.recovery.operation.GetAccountRecoveryChallenge
import com.bookk.auth.domain.api.recovery.operation.StartAccountRecovery
import com.bookk.auth.domain.api.registration.entity.RegistrationChallengeResponse
import com.bookk.auth.domain.api.registration.operation.FinishPasskeyRegistration
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.auth.microservice.route.AuthRouting.Api.Auth.Recovery
import com.bookk.auth.microservice.route.api.model.AccountRecoveryStartRequest
import com.bookk.auth.microservice.route.api.model.EmailConfirmation
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.email.EmailCodeError
import library.email.EmailErrorCodes
import library.email.EmailVerificationStarted
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class AccountRecoveryTest {

    private class SutFixture {
        val start = mockk<StartAccountRecovery>()
        val getChallenge = mockk<GetAccountRecoveryChallenge>()
        val finish = mockk<FinishAccountRecovery>()

        fun install(builder: ApplicationTestBuilder) {
            builder.setupApplication(
                diModule = module {
                    single { start }
                    single { getChallenge }
                    single { finish }
                },
                routeUnderTest = { accountRecovery() },
            )
        }
    }

    private fun ApplicationTestBuilder.installedFixture(): SutFixture {
        return SutFixture().also { it.install(this) }
    }

    private suspend fun HttpResponse.statusAndCode(): Pair<HttpStatusCode, Int> {
        return status to body<SimpleServerError>().errorCode
    }

    @Test
    fun `should start a recovery without signing in`() = routeTest {
        given()
        val fixture = installedFixture()
        val started = EmailVerificationStarted.stub()
        coEvery { fixture.start(EMAIL, Language.PL) } returns Result.success(started)

        whenn()
        val response = createTestClient().post(Recovery.Start()) {
            header(HttpHeaders.AcceptLanguage, "pl")
            setBody(AccountRecoveryStartRequest(EMAIL))
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(started, response.body<EmailVerificationStarted>())
    }

    @Test
    fun `should answer every start error with its status and code`() = routeTest {
        given()
        val fixture = installedFixture()
        val errors = listOf<BusinessError>(
            StartAccountRecovery.Error.InvalidEmailFormat(),
            StartAccountRecovery.Error.EmailDomainUnsupported(),
            EmailCodeError.ResendTooSoon(),
        )
        coEvery { fixture.start(any(), any()) } returnsMany errors.map { Result.failure(it) }

        whenn()
        val answers = errors.map {
            createTestClient()
                .post(Recovery.Start()) { setBody(AccountRecoveryStartRequest(EMAIL)) }
                .statusAndCode()
        }

        then()
        val expected = listOf(
            HttpStatusCode.UnprocessableEntity to AuthErrorCodes.INVALID_EMAIL_FORMAT,
            HttpStatusCode.UnprocessableEntity to AuthErrorCodes.EMAIL_DOMAIN_UNSUPPORTED,
            HttpStatusCode.TooManyRequests to EmailErrorCodes.EMAIL_CODE_RESEND_TOO_SOON,
        )
        assertEquals(expected, answers)
    }

    @Test
    fun `should exchange the emailed code for a passkey challenge`() = routeTest {
        given()
        val fixture = installedFixture()
        val verificationId = Uuid.random()
        val challenge = RegistrationChallengeResponse.stub()
        coEvery { fixture.getChallenge(verificationId, "123456") } returns Result.success(challenge)

        whenn()
        val response = createTestClient().post(Recovery.Challenge()) {
            setBody(EmailConfirmation(verificationId, "123456"))
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(challenge, response.body<RegistrationChallengeResponse>())
    }

    @Test
    fun `should answer every code error with its status and code`() = routeTest {
        given()
        val fixture = installedFixture()
        val errors = listOf<BusinessError>(
            EmailCodeError.Invalid(),
            EmailCodeError.Expired(),
            EmailCodeError.AttemptsExceeded(),
        )
        coEvery { fixture.getChallenge(any(), any()) } returnsMany errors.map { Result.failure(it) }

        whenn()
        val answers = errors.map {
            createTestClient()
                .post(Recovery.Challenge()) { setBody(EmailConfirmation(Uuid.random(), "123456")) }
                .statusAndCode()
        }

        then()
        val expected = listOf(
            HttpStatusCode.UnprocessableEntity to EmailErrorCodes.EMAIL_CODE_INVALID,
            HttpStatusCode.UnprocessableEntity to EmailErrorCodes.EMAIL_CODE_EXPIRED,
            HttpStatusCode.UnprocessableEntity to EmailErrorCodes.EMAIL_CODE_ATTEMPTS_EXCEEDED,
        )
        assertEquals(expected, answers)
    }

    @Test
    fun `should sign the device in once the new passkey is verified`() = routeTest {
        given()
        val fixture = installedFixture()
        val request = AccountRecoveryFinishRequest.stub()
        val tokens = AuthTokens.stub(refreshToken = "refresh")
        coEvery { fixture.finish(request, Language.UK) } returns Result.success(tokens)

        whenn()
        val response = createTestClient().post(Recovery.Finish()) {
            header(HttpHeaders.AcceptLanguage, "uk")
            setBody(request)
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("refresh", response.body<AuthTokens>().refreshToken)
        assertNull(response.refreshTokenCookie())
        coVerify(exactly = 1) { fixture.finish(request, Language.UK) }
    }

    @Test
    fun `should set the refresh token as a cookie and leave it out of the body for a cookie session`() = routeTest {
        given()
        val fixture = installedFixture()
        val tokens = AuthTokens.stub(refreshToken = "refresh")
        coEvery { fixture.finish(any(), any()) } returns Result.success(tokens)

        whenn()
        val response = createTestClient().post(Recovery.Finish()) {
            setBody(AccountRecoveryFinishRequest.stub(cookieSession = true))
        }

        then()
        assertNull(response.body<AuthTokens>().refreshToken)
        val cookie = requireNotNull(response.refreshTokenCookie())
        assertEquals("refresh", cookie.value)
        assertTrue(cookie.isLimitedToRefresh())
    }

    @Test
    fun `should answer every finish error with its status and code and set no cookie`() = routeTest {
        given()
        val fixture = installedFixture()
        val errors = listOf<BusinessError>(
            FinishAccountRecovery.Error.RecoveryNotOpen(),
            FinishPasskeyRegistration.Error.ChallengeWindowExpired(),
            FinishPasskeyRegistration.Error.VerificationFailed(),
        )
        coEvery { fixture.finish(any(), any()) } returnsMany errors.map { Result.failure(it) }

        whenn()
        val responses = errors.map {
            createTestClient().post(Recovery.Finish()) {
                setBody(AccountRecoveryFinishRequest.stub(cookieSession = true))
            }
        }

        then()
        val expected = listOf(
            HttpStatusCode.UnprocessableEntity to AuthErrorCodes.ACCOUNT_RECOVERY_NOT_OPEN,
            HttpStatusCode.UnprocessableEntity to AuthErrorCodes.CHALLENGE_WINDOW_EXPIRED,
            HttpStatusCode.UnprocessableEntity to AuthErrorCodes.VERIFICATION_FAILED,
        )
        assertEquals(expected, responses.map { it.statusAndCode() })
        assertTrue(responses.all { it.refreshTokenCookie() == null })
    }

    private companion object {
        const val EMAIL = "jane@example.com"
    }
}
