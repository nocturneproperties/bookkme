package com.bookk.debug.microservice.route

import com.bookk.auth.domain.api.error.AuthErrorCodes
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.debug.microservice.signin.SignInWithoutPasskey
import com.bookk.debug.microservice.signin.SignInWithoutPasskeyRequest
import com.bookk.user.domain.api.error.UserErrorCodes
import com.bookk.user.domain.api.operation.CreateUser
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module

internal class SignInTest {

    @Test
    fun `should return tokens without any credential`() = routeTest {
        given()
        val useCase: SignInWithoutPasskey = mockk()
        val request = SignInWithoutPasskeyRequest.stub(name = null, lastName = null, acceptedDocuments = null)
        val tokens = AuthTokens("access", "refresh")
        coEvery { useCase.invoke(request, Language.UK) } returns Result.success(tokens)
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { signIn() })

        whenn()
        val response = createTestClient().post(DebugRouting.Api.SignIn()) {
            header(HttpHeaders.AcceptLanguage, "uk")
            setBody(request)
        }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(tokens, response.body<AuthTokens>())
    }

    @Test
    fun `should answer INVALID_EMAIL_FORMAT for an invalid email`() = assertFailure(
        SignInWithoutPasskey.Error.InvalidEmailFormat(),
        AuthErrorCodes.INVALID_EMAIL_FORMAT,
    )

    @Test
    fun `should answer EMAIL_DOMAIN_UNSUPPORTED for a new placeholder address`() = assertFailure(
        SignInWithoutPasskey.Error.EmailDomainUnsupported(),
        AuthErrorCodes.EMAIL_DOMAIN_UNSUPPORTED,
    )

    @Test
    fun `should answer LEGAL_DOCUMENTS_NOT_ACCEPTED for a new account without documents`() = assertFailure(
        CreateUser.Error.LegalDocumentsNotAccepted(),
        UserErrorCodes.LEGAL_DOCUMENTS_NOT_ACCEPTED,
    )

    private fun assertFailure(error: BusinessError, errorCode: Int) = routeTest {
        given()
        val useCase: SignInWithoutPasskey = mockk()
        coEvery { useCase.invoke(any(), any()) } returns Result.failure(error)
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { signIn() })

        whenn()
        val response = createTestClient().post(DebugRouting.Api.SignIn()) {
            setBody(SignInWithoutPasskeyRequest.stub())
        }

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(errorCode, response.body<SimpleServerError>().errorCode)
    }
}
