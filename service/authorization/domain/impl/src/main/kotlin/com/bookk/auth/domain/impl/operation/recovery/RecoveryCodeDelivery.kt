package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryAttempt
import com.bookk.auth.domain.datasource.AccountRecoveryDataSource
import com.bookk.auth.domain.impl.email.AuthEmails
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.trace.Trace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import library.email.EmailMessage
import library.email.EmailSender
import library.email.PreparedEmailCode
import org.slf4j.LoggerFactory
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.uuid.Uuid

private val recoveryCodeDeliveryLogger = LoggerFactory.getLogger(RecoveryCodeDelivery::class.java)

internal class RecoveryCodeDelivery(
    private val recoverableAccounts: RecoverableAccounts,
    private val accountRecoveryDataSource: AccountRecoveryDataSource,
    private val emailSender: EmailSender,
    private val backgroundScope: CoroutineScope,
) {

    suspend fun sendInBackground(email: String, prepared: PreparedEmailCode, language: Language) {
        backgroundScope.launch(Trace.current() ?: EmptyCoroutineContext) {
            runSuspendCatching { sendIfRecoveryIsOpen(email, prepared, language) }
                .onFailure { recoveryCodeDeliveryLogger.warn("An account recovery code was not sent", it) }
        }
    }

    private suspend fun sendIfRecoveryIsOpen(email: String, prepared: PreparedEmailCode, language: Language) {
        val recoverable = recoverableAccounts.findByEmail(email) ?: return
        val message =
            EmailMessage(to = recoverable.user.email, content = AuthEmails.accountRecoveryCode(language, prepared.code))

        rememberOpening(prepared.verification.verificationId, recoverable.account)
        emailSender.send(message).getOrThrow()
        recoveryCodeDeliveryLogger.info("Emailed an account recovery code to user {}", recoverable.user.id)
    }

    private suspend fun rememberOpening(verificationId: Uuid, account: Authentication) {
        val allowedUntil = requireNotNull(account.recoveryAllowedUntil)
        accountRecoveryDataSource.saveAttempt(
            verificationId.toString(),
            AccountRecoveryAttempt(account.id, allowedUntil),
        )
    }
}
