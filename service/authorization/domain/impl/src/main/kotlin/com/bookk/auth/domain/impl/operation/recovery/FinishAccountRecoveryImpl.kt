package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryAttempt
import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryFinishRequest
import com.bookk.auth.domain.api.recovery.operation.FinishAccountRecovery
import com.bookk.auth.domain.api.recovery.operation.FinishAccountRecovery.Error.RecoveryNotOpen
import com.bookk.auth.domain.api.registration.operation.FinishPasskeyRegistration
import com.bookk.auth.domain.api.registration.operation.FinishPasskeyRegistration.Error.ChallengeWindowExpired
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.auth.domain.datasource.AccountRecoveryDataSource
import com.bookk.auth.domain.impl.operation.DeviceSignIn
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.server.auth.client.AuthEvent
import kotlin.time.Clock

internal class FinishAccountRecoveryImpl(
    private val accountRecoveryDataSource: AccountRecoveryDataSource,
    private val finishPasskeyRegistration: FinishPasskeyRegistration,
    private val accountDataSource: AccountDataSource,
    private val deviceSignIn: DeviceSignIn,
    private val eventProducer: StandardEventProducer,
    private val transactionManager: TransactionManager,
) : FinishAccountRecovery {
    override suspend fun invoke(
        request: AccountRecoveryFinishRequest,
        language: Language,
    ): Result<AuthTokens> = runSuspendCatching {
        val attempt = accountRecoveryDataSource.getAttempt(request.requestId) ?: throw ChallengeWindowExpired()
        val passkey = finishPasskeyRegistration.verifyRequest(request).getOrThrow()

        transactionManager.transactionOrThrow {
            val account = lockRecoverableAccount(attempt)

            finishPasskeyRegistration.attachOwner(account.id, passkey)
            accountDataSource.closeRecovery(account.id)
            eventProducer.send(AuthEvent.AccountRecovered(account.userId))
            deviceSignIn.signIn(account, request.deviceInfo.deviceUUID, request.deviceInfo.deviceName, language)
        }
    }

    private suspend fun lockRecoverableAccount(attempt: AccountRecoveryAttempt): Authentication {
        return accountDataSource.getAuthRecordByIdForUpdate(attempt.authId)
            ?.takeIf { attempt.isStillOpenFor(it, Clock.System.now()) }
            ?: throw RecoveryNotOpen()
    }
}
