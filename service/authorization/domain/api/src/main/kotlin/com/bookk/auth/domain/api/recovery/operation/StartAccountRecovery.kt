package com.bookk.auth.domain.api.recovery.operation

import com.bookk.auth.domain.api.error.AuthErrorCodes
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Language
import io.ktor.http.HttpStatusCode
import library.email.EmailVerificationStarted

interface StartAccountRecovery {
    suspend operator fun invoke(email: String, language: Language): Result<EmailVerificationStarted>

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
