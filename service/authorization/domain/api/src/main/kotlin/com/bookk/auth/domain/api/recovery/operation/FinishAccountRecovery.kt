package com.bookk.auth.domain.api.recovery.operation

import com.bookk.auth.domain.api.error.AuthErrorCodes
import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryFinishRequest
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Language
import io.ktor.http.HttpStatusCode

interface FinishAccountRecovery {
    suspend operator fun invoke(request: AccountRecoveryFinishRequest, language: Language): Result<AuthTokens>

    sealed interface Error {
        class RecoveryNotOpen :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AuthErrorCodes.ACCOUNT_RECOVERY_NOT_OPEN,
                message = "Recovery is no longer open for this account",
            ),
            Error
    }
}
