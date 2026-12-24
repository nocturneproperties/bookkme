package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.recovery.operation.StartAccountRecovery
import com.bookk.auth.domain.api.recovery.operation.StartAccountRecovery.Error.EmailDomainUnsupported
import com.bookk.auth.domain.api.recovery.operation.StartAccountRecovery.Error.InvalidEmailFormat
import com.bookk.auth.domain.impl.email.EmailPurpose
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.runSuspendCatching
import library.email.EmailCodeIssuer
import library.email.EmailVerificationStarted
import library.email.PlaceholderEmail
import library.validation.EmailValidator

internal class StartAccountRecoveryImpl(
    private val emailCodeIssuer: EmailCodeIssuer,
    private val recoveryCodeDelivery: RecoveryCodeDelivery,
) : StartAccountRecovery {
    override suspend fun invoke(
        email: String,
        language: Language,
    ): Result<EmailVerificationStarted> = runSuspendCatching {
        if (!EmailValidator.isValid(email)) throw InvalidEmailFormat()
        if (PlaceholderEmail.isPlaceholder(email)) throw EmailDomainUnsupported()

        val prepared = emailCodeIssuer.prepare(email, EmailPurpose.ACCOUNT_RECOVERY).getOrThrow()
        recoveryCodeDelivery.sendInBackground(email, prepared, language)
        prepared.verification
    }
}
