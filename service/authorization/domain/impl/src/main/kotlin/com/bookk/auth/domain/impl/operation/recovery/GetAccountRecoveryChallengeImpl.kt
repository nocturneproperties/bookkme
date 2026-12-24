package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryAttempt
import com.bookk.auth.domain.api.recovery.operation.GetAccountRecoveryChallenge
import com.bookk.auth.domain.api.registration.entity.RegistrationChallengeResponse
import com.bookk.auth.domain.api.registration.operation.StartPasskeyRegistration
import com.bookk.auth.domain.datasource.AccountRecoveryDataSource
import com.bookk.auth.domain.impl.email.EmailPurpose
import library.email.EmailCodeError
import library.email.EmailCodeRedeemer
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class GetAccountRecoveryChallengeImpl(
    private val emailCodeRedeemer: EmailCodeRedeemer,
    private val recoverableAccounts: RecoverableAccounts,
    private val startPasskeyRegistration: StartPasskeyRegistration,
    private val accountRecoveryDataSource: AccountRecoveryDataSource,
) : GetAccountRecoveryChallenge {
    override suspend fun invoke(
        verificationId: Uuid,
        emailCode: String,
    ): Result<RegistrationChallengeResponse> {
        return emailCodeRedeemer.redeem(verificationId, emailCode, ownerId = verificationId) { verified ->
            if (verified.purpose != EmailPurpose.ACCOUNT_RECOVERY) throw EmailCodeError.Invalid()
            val opening =
                accountRecoveryDataSource.getAttempt(verificationId.toString()) ?: throw EmailCodeError.Invalid()
            val recoverable = getRecoverable(verified.email, opening)

            startChallenge(recoverable).also { accountRecoveryDataSource.saveAttempt(it.requestId, opening) }
        }
    }

    private suspend fun getRecoverable(email: String, opening: AccountRecoveryAttempt): RecoverableAccount {
        return recoverableAccounts.findByEmail(email)
            ?.takeIf { opening.isStillOpenFor(it.account, Clock.System.now()) }
            ?: throw EmailCodeError.Invalid()
    }

    private suspend fun startChallenge(recoverable: RecoverableAccount): RegistrationChallengeResponse {
        val displayName = "${recoverable.user.name} ${recoverable.user.lastName}".trim()
        return startPasskeyRegistration(recoverable.account.uuid, displayName).getOrThrow()
    }
}
