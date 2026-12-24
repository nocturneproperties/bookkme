package com.bookk.debug.microservice.signin

import com.bookk.auth.domain.api.error.AuthErrorCodes
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Language
import io.ktor.http.HttpStatusCode

interface SignInWithoutPasskey {
    suspend operator fun invoke(request: SignInWithoutPasskeyRequest, language: Language): Result<AuthTokens>

    sealed interface Error {
        class InvalidEmailFormat :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AuthErrorCodes.INVALID_EMAIL_FORMAT,
                message = "Invalid email format",
            ),
            Error

        class EmailDomainUnsupported :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AuthErrorCodes.EMAIL_DOMAIN_UNSUPPORTED,
                message = "Email addresses on this domain are not supported",
            ),
            Error
    }
}
