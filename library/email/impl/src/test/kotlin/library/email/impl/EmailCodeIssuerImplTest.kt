package library.email.impl

import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import library.email.EmailCodeError
import library.email.EmailContent
import library.email.EmailMessage
import library.email.EmailSendError
import library.email.EmailSender
import library.email.PlaceholderEmail
import library.email.VerifiedEmail
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.SecureRandom
import kotlin.test.assertNotNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource
import kotlin.uuid.Uuid

internal class EmailCodeIssuerImplTest {

    private class SutFixture {
        val timeSource = TestTimeSource()
        val start = Instant.parse("2026-11-07T10:00:00Z")
        val clock = object : Clock {
            private val startMark = timeSource.markNow()

            override fun now(): Instant = start + startMark.elapsedNow()
        }
        val hasher = EmailCodeHasher.fromSecret("0123456789abcdef0123456789abcdef-test-secret")
        val store = EmailCodeStore(InMemoryCacheClient(timeSource = timeSource), hasher)
        val sender = mockk<EmailSender>()
        val sentMessages = mutableListOf<EmailMessage>()
        val renderedCodes = mutableListOf<String>()
        val ownerId = Uuid.random()
        val meterRegistry = SimpleMeterRegistry()
        val sut = EmailCodeIssuerImpl(store, hasher, sender, SecureRandom(), clock, EmailCodeMetrics(meterRegistry))

        init {
            coEvery { sender.send(any()) } answers {
                sentMessages += firstArg<EmailMessage>()
                Result.success(Unit)
            }
        }

        fun limitedAddresses(): Double {
            return meterRegistry.find(EmailCodeMetrics.SEND_LIMITED).counter()?.count() ?: 0.0
        }

        suspend fun issue(email: String = EMAIL) = sut.issue(email, PURPOSE, ownerId) { code ->
            renderedCodes += code
            EmailContent.stub(textBody = "Your code is $code")
        }
    }

    @Test
    fun `should log an emailed code by its purpose, never by its address or code`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val lines = CapturedLog(EmailCodeIssuerImpl::class.java.name).use { log ->
            fixture.issue()
            log.linesVisibleInProduction()
        }

        then()
        assertTrue("Emailed a $PURPOSE code" in lines) { "$lines" }
        assertTrue(lines.none { EMAIL in it || fixture.renderedCodes.single() in it }) { "$lines" }
    }

    @Test
    fun `should email a six digit code and say when it expires and when a new one can be sent`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.issue()

        then()
        val started = result.getOrThrow()
        assertEquals(fixture.start + EmailCodeIssuerImpl.CODE_LIFETIME, started.expiresAt)
        assertEquals(fixture.start + EmailCodeIssuerImpl.RESEND_COOLDOWN, started.resendAvailableAt)
        val code = fixture.renderedCodes.single()
        assertTrue(code.matches(Regex("\\d{6}"))) { code }
        val message = fixture.sentMessages.single()
        assertEquals(EMAIL, message.to)
        assertEquals("Your code is $code", message.content.textBody)
    }

    @Test
    fun `should store the session for its owner and purpose without the code itself`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val started = fixture.issue().getOrThrow()

        then()
        val session = assertNotNull(fixture.store.session(started.verificationId))
        val code = fixture.renderedCodes.single()
        assertEquals(fixture.ownerId, session.ownerId)
        assertEquals(EMAIL, session.email)
        assertEquals(PURPOSE, session.purpose)
        assertFalse(session.codeHash.contains(code))
        assertEquals(started.verificationId, fixture.store.latest(fixture.ownerId))
    }

    @Test
    fun `should refuse a second code to the same address within the cooldown without sending it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.issue().getOrThrow()
        fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN - 1.seconds

        whenn()
        val result = fixture.issue()

        then()
        assertTrue(result.exceptionOrNull() is EmailCodeError.ResendTooSoon) { result.toString() }
        assertEquals(1, fixture.sentMessages.size)
    }

    @Test
    fun `should send a new code once the cooldown has passed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.issue().getOrThrow()
        fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN + 1.seconds

        whenn()
        val result = fixture.issue()

        then()
        assertTrue(result.isSuccess) { result.toString() }
        assertEquals(2, fixture.sentMessages.size)
    }

    @Test
    fun `should not let one address's cooldown hold up another address`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.issue(EMAIL).getOrThrow()

        whenn()
        val result = fixture.issue("other@example.com")

        then()
        assertTrue(result.isSuccess) { result.toString() }
    }

    @Test
    fun `should refuse more than five codes to one address within an hour`() = runUnitTest {
        given()
        val fixture = SutFixture()
        repeat(EmailCodeIssuerImpl.MAX_SENDS_PER_WINDOW) {
            fixture.issue().getOrThrow()
            fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN + 1.seconds
        }

        whenn()
        val result = fixture.issue()

        then()
        assertTrue(result.exceptionOrNull() is EmailCodeError.ResendTooSoon) { result.toString() }
        assertEquals(EmailCodeIssuerImpl.MAX_SENDS_PER_WINDOW, fixture.sentMessages.size)
    }

    @Test
    fun `should count an address once when it reaches the hourly send limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        repeat(EmailCodeIssuerImpl.MAX_SENDS_PER_WINDOW) {
            fixture.issue().getOrThrow()
            fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN + 1.seconds
        }

        whenn()
        repeat(3) {
            fixture.issue()
            fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN + 1.seconds
        }

        then()
        assertEquals(1.0, fixture.limitedAddresses())
    }

    @Test
    fun `should not count sends within the hourly limit`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        repeat(EmailCodeIssuerImpl.MAX_SENDS_PER_WINDOW) {
            fixture.issue().getOrThrow()
            fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN + 1.seconds
        }

        then()
        assertEquals(0.0, fixture.limitedAddresses())
    }

    @Test
    fun `should send to the address again once the hour has passed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        repeat(EmailCodeIssuerImpl.MAX_SENDS_PER_WINDOW) {
            fixture.issue().getOrThrow()
            fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN + 1.seconds
        }
        fixture.timeSource += EmailCodeIssuerImpl.SEND_LIMIT_WINDOW

        whenn()
        val result = fixture.issue()

        then()
        assertTrue(result.isSuccess) { result.toString() }
    }

    @Test
    fun `should pass an undeliverable address on and let the user send again at once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.sender.send(any()) } returns Result.failure(EmailSendError.Undeliverable())
        val refused = fixture.issue()
        coEvery { fixture.sender.send(any()) } returns Result.success(Unit)

        whenn()
        val result = fixture.issue()

        then()
        assertTrue(refused.exceptionOrNull() is EmailSendError.Undeliverable) { refused.toString() }
        assertTrue(result.isSuccess) { result.toString() }
    }

    @Test
    fun `should refuse a placeholder address as undeliverable without sending or holding up a retry`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val placeholder = PlaceholderEmail.forTelegramUser(123456789)

        whenn()
        val first = fixture.issue(placeholder)
        val second = fixture.issue(placeholder)

        then()
        assertTrue(first.exceptionOrNull() is EmailSendError.Undeliverable) { first.toString() }
        assertTrue(second.exceptionOrNull() is EmailSendError.Undeliverable) { second.toString() }
        coVerify(exactly = 0) { fixture.sender.send(any()) }
    }

    @Test
    fun `should keep the previous code current when sending the new one failed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val first = fixture.issue().getOrThrow()
        fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN + 1.seconds
        coEvery { fixture.sender.send(any()) } returns Result.failure(IllegalStateException("Mail API is down"))

        whenn()
        val result = fixture.issue()

        then()
        assertTrue(result.isFailure)
        assertEquals(first.verificationId, fixture.store.latest(fixture.ownerId))
    }

    @Test
    fun `should let the user send again at once after sending was cancelled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.sender.send(any()) } coAnswers { awaitCancellation() }
        val sending = launch { fixture.issue() }
        runCurrent()
        sending.cancelAndJoin()
        coEvery { fixture.sender.send(any()) } returns Result.success(Unit)

        whenn()
        val result = fixture.issue()

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 2) { fixture.sender.send(any()) }
    }

    @Test
    fun `should prepare a code without sending it and say when it expires`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val prepared = fixture.sut.prepare(EMAIL, PURPOSE).getOrThrow()

        then()
        assertTrue(prepared.code.matches(Regex("\\d{6}"))) { prepared.code }
        assertEquals(fixture.start + EmailCodeIssuerImpl.CODE_LIFETIME, prepared.verification.expiresAt)
        assertEquals(fixture.start + EmailCodeIssuerImpl.RESEND_COOLDOWN, prepared.verification.resendAvailableAt)
        assertTrue(fixture.sentMessages.isEmpty())
    }

    @Test
    fun `should let whoever holds the verification redeem a prepared code`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val prepared = fixture.sut.prepare(EMAIL, PURPOSE).getOrThrow()
        val verificationId = prepared.verification.verificationId
        val redeemer = EmailCodeRedeemerImpl(fixture.store, fixture.hasher, EmailCodeMetrics(fixture.meterRegistry))

        whenn()
        val verified = redeemer.redeem(verificationId, prepared.code, ownerId = verificationId) { it }

        then()
        assertEquals(VerifiedEmail(EMAIL, PURPOSE), verified.getOrThrow())
    }

    @Test
    fun `should hold up a second prepared code within the cooldown like a sent one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.prepare(EMAIL, PURPOSE).getOrThrow()
        fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN - 1.seconds

        whenn()
        val prepared = fixture.sut.prepare(EMAIL, PURPOSE)
        val issued = fixture.issue()

        then()
        assertTrue(prepared.exceptionOrNull() is EmailCodeError.ResendTooSoon) { prepared.toString() }
        assertTrue(issued.exceptionOrNull() is EmailCodeError.ResendTooSoon) { issued.toString() }
    }

    @Test
    fun `should refuse more than five prepared codes for one address within an hour`() = runUnitTest {
        given()
        val fixture = SutFixture()
        repeat(EmailCodeIssuerImpl.MAX_SENDS_PER_WINDOW) {
            fixture.sut.prepare(EMAIL, PURPOSE).getOrThrow()
            fixture.timeSource += EmailCodeIssuerImpl.RESEND_COOLDOWN
        }

        whenn()
        val result = fixture.sut.prepare(EMAIL, PURPOSE)

        then()
        assertTrue(result.exceptionOrNull() is EmailCodeError.ResendTooSoon) { result.toString() }
        assertEquals(1.0, fixture.limitedAddresses())
    }

    @Test
    fun `should refuse to prepare a code for a placeholder address`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut.prepare(PlaceholderEmail.forTelegramUser(1), PURPOSE)

        then()
        assertTrue(result.exceptionOrNull() is EmailSendError.Undeliverable) { result.toString() }
    }

    private companion object {
        const val EMAIL = "client@example.com"
        const val PURPOSE = "verify"
    }
}
