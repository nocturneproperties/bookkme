package library.email.impl

import com.bookk.core.domain.entity.runCleaningUpOnFailure
import com.bookk.core.domain.entity.runSuspendCatching
import library.email.EmailCodeError
import library.email.EmailCodeIssuer
import library.email.EmailContent
import library.email.EmailMessage
import library.email.EmailSendError
import library.email.EmailSender
import library.email.EmailVerificationStarted
import library.email.PlaceholderEmail
import library.email.PreparedEmailCode
import org.slf4j.LoggerFactory
import java.util.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

internal class EmailCodeIssuerImpl(
    private val store: EmailCodeStore,
    private val hasher: EmailCodeHasher,
    private val sender: EmailSender,
    private val random: Random,
    private val clock: Clock,
    private val metrics: EmailCodeMetrics,
) : EmailCodeIssuer {

    override suspend fun issue(
        email: String,
        purpose: String,
        ownerId: Uuid,
        render: (code: String) -> EmailContent,
    ): Result<EmailVerificationStarted> = runSuspendCatching {
        withinSendLimits(email) {
            val verificationId = Uuid.random()
            val code = newEmailCode(random)
            saveSession(verificationId, code, ownerId, email, purpose)
            sender.send(EmailMessage(to = email, content = render(code))).getOrThrow()
            logger.info("Emailed a {} code", purpose)
            store.markLatest(ownerId, verificationId, CODE_LIFETIME)
            verificationStarted(verificationId)
        }
    }

    override suspend fun prepare(email: String, purpose: String): Result<PreparedEmailCode> = runSuspendCatching {
        withinSendLimits(email) {
            val verificationId = Uuid.random()
            val code = newEmailCode(random)
            saveSession(verificationId, code, ownerId = verificationId, email, purpose)
            store.markLatest(ownerId = verificationId, verificationId, CODE_LIFETIME)
            PreparedEmailCode(verificationStarted(verificationId), code)
        }
    }

    private suspend fun <T> withinSendLimits(email: String, block: suspend () -> T): T {
        if (PlaceholderEmail.isPlaceholder(email)) throw EmailSendError.Undeliverable()
        if (!store.claimCooldown(email, RESEND_COOLDOWN)) throw EmailCodeError.ResendTooSoon()

        return runCleaningUpOnFailure(cleanUp = { store.releaseCooldown(email) }) {
            countSend(email)
            block()
        }
    }

    private suspend fun countSend(email: String) {
        val sendsInWindow = store.countSend(email, SEND_LIMIT_WINDOW)
        if (sendsInWindow == MAX_SENDS_PER_WINDOW + 1L) metrics.sendLimitReached()
        if (sendsInWindow > MAX_SENDS_PER_WINDOW) throw EmailCodeError.ResendTooSoon()
    }

    private suspend fun saveSession(
        verificationId: Uuid,
        code: String,
        ownerId: Uuid,
        email: String,
        purpose: String,
    ) {
        val session = EmailCodeSession(ownerId, email, purpose, hasher.codeHash(verificationId, code))
        store.saveSession(verificationId, session, CODE_LIFETIME)
    }

    private fun verificationStarted(verificationId: Uuid): EmailVerificationStarted {
        val now = clock.now()
        return EmailVerificationStarted(
            verificationId = verificationId,
            expiresAt = now + CODE_LIFETIME,
            resendAvailableAt = now + RESEND_COOLDOWN,
        )
    }

    companion object {
        private val logger = LoggerFactory.getLogger(EmailCodeIssuerImpl::class.java)
        val CODE_LIFETIME = 10.minutes
        val RESEND_COOLDOWN = 60.seconds
        val SEND_LIMIT_WINDOW = 1.hours
        const val MAX_SENDS_PER_WINDOW = 5
        const val CODE_LENGTH = 6
    }
}
