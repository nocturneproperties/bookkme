package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryAttempt
import com.bookk.auth.domain.api.recovery.operation.StartAccountRecovery
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.auth.domain.datasource.AccountRecoveryDataSource
import com.bookk.auth.domain.impl.email.AuthEmails
import com.bookk.auth.domain.impl.email.EmailPurpose
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Language
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import com.bookk.server.user.client.UserClient
import com.bookk.server.user.client.api.UserSnapshot
import com.bookk.user.domain.api.operation.GetUserByEmail
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import library.email.EmailCodeError
import library.email.PlaceholderEmail
import library.email.VerifiedEmail
import library.email.test.EmailTestMailbox
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

internal class StartAccountRecoveryImplTest {

    private class SutFixture(testScope: TestScope) {
        val userClient = mockk<UserClient>()
        val accountDataSource = mockk<AccountDataSource>()
        val transactionManager = mockk<TransactionManager> { mockTransaction() }
        val accountRecoveryDataSource = mockk<AccountRecoveryDataSource>(relaxUnitFun = true)
        val mailbox = EmailTestMailbox()
        val recoverableAccounts = RecoverableAccounts(userClient, accountDataSource, transactionManager)
        val sut = StartAccountRecoveryImpl(
            mailbox.issuer,
            RecoveryCodeDelivery(
                recoverableAccounts,
                accountRecoveryDataSource,
                mailbox.sender,
                testScope.backgroundScope,
            ),
        )
        val user = UserSnapshot.stub(email = EMAIL)
        val open = Authentication.stub(userId = user.id, recoveryAllowedUntil = Clock.System.now() + 2.days)

        init {
            coEvery { userClient.getUserByEmail(EMAIL) } returns Result.success(user)
            coEvery { accountDataSource.getAuthRecordByUserId(user.id) } returns open
        }
    }

    @Test
    fun `should send the code in the trace of the request that asked for it`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val trace = Trace.start("request:1")

        whenn()
        val traces = CapturedLog(RecoveryCodeDelivery::class.java.name).use { log ->
            withContext(trace) { fixture.sut.invoke(EMAIL, Language.PL).getOrThrow() }
            runCurrent()
            log.tracesOf("Emailed an account recovery code to user ${fixture.user.id}")
        }

        then()
        assertEquals(listOf(trace), traces)
    }

    @Test
    fun `should email a recovery code when recovery is open`() = runUnitTest {
        given()
        val fixture = SutFixture(this)

        whenn()
        val started = fixture.sut.invoke(EMAIL, Language.PL).getOrThrow()
        runCurrent()

        then()
        val code = fixture.mailbox.codeSentTo(EMAIL)
        assertEquals(AuthEmails.accountRecoveryCode(Language.PL, code), fixture.mailbox.sent.single().content)
        val id = started.verificationId
        val redeemed = fixture.mailbox.redeemer.redeem(id, code, ownerId = id) { it }
        assertEquals(VerifiedEmail(EMAIL, EmailPurpose.ACCOUNT_RECOVERY), redeemed.getOrThrow())
    }

    @Test
    fun `should remember the opening the code belongs to before sending it`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val sentBefore = mutableListOf<Int>()
        coEvery { fixture.accountRecoveryDataSource.saveAttempt(any(), any()) } answers {
            sentBefore += fixture.mailbox.sent.size
        }

        whenn()
        val started = fixture.sut.invoke(EMAIL, Language.EN).getOrThrow()
        runCurrent()

        then()
        val opening = AccountRecoveryAttempt(fixture.open.id, requireNotNull(fixture.open.recoveryAllowedUntil))
        coVerify(exactly = 1) {
            fixture.accountRecoveryDataSource.saveAttempt(started.verificationId.toString(), opening)
        }
        assertEquals(listOf(0), sentBefore)
        assertEquals(1, fixture.mailbox.sent.size)
    }

    @Test
    fun `should send the code to the address stored in the account and not to the typed one`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val stored = "Stored@example.com"
        coEvery { fixture.userClient.getUserByEmail(EMAIL) } returns
            Result.success(UserSnapshot.stub(id = fixture.user.id, email = stored))

        whenn()
        fixture.sut.invoke(EMAIL, Language.EN)
        runCurrent()

        then()
        assertEquals(listOf(stored), fixture.mailbox.sent.map { it.to })
    }

    @Test
    fun `should answer the same without sending anything for an unknown email`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        coEvery { fixture.userClient.getUserByEmail(EMAIL) } returns Result.failure(GetUserByEmail.Error.UserNotFound())

        whenn()
        val result = fixture.sut.invoke(EMAIL, Language.EN)
        runCurrent()

        then()
        assertTrue(result.isSuccess) { result.toString() }
        assertTrue(fixture.mailbox.sent.isEmpty())
    }

    @Test
    fun `should answer the same without sending anything when recovery is closed, expired or for a demo`() =
        runUnitTest {
            given()
            val now = Clock.System.now()
            val accounts = listOf(
                null,
                Authentication.stub(recoveryAllowedUntil = null),
                Authentication.stub(recoveryAllowedUntil = now - 1.minutes),
                Authentication.stub(recoveryAllowedUntil = now + 1.days, demoExpiresAt = now + 1.days),
            )
            val fixtures = accounts.map { account ->
                SutFixture(this).apply {
                    coEvery { accountDataSource.getAuthRecordByUserId(user.id) } returns account
                }
            }

            whenn()
            val results = fixtures.map { it.sut.invoke(EMAIL, Language.EN) }
            runCurrent()

            then()
            assertTrue(results.all { it.isSuccess }) { results.toString() }
            assertTrue(fixtures.all { it.mailbox.sent.isEmpty() })
        }

    @Test
    fun `should answer before the account is looked up`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        coEvery { fixture.userClient.getUserByEmail(EMAIL) } coAnswers { CompletableDeferred<Nothing>().await() }

        whenn()
        val result = fixture.sut.invoke(EMAIL, Language.EN)

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 0) { fixture.userClient.getUserByEmail(any()) }
    }

    @Test
    fun `should hold up a second code the same way whether recovery is open, closed or undeliverable`() = runUnitTest {
        given()
        val open = SutFixture(this)
        val closed = SutFixture(this).apply {
            coEvery { accountDataSource.getAuthRecordByUserId(user.id) } returns Authentication.stub()
        }
        val undeliverable = SutFixture(this).apply { mailbox.refusesDelivery = true }
        val fixtures = listOf(open, closed, undeliverable)
        val first = fixtures.map { it.sut.invoke(EMAIL, Language.EN) }
        runCurrent()

        whenn()
        val second = fixtures.map { it.sut.invoke(EMAIL, Language.EN) }
        fixtures.forEach { it.mailbox.timeSource += 60.seconds }
        val third = fixtures.map { it.sut.invoke(EMAIL, Language.EN) }

        then()
        assertTrue(first.all { it.isSuccess }) { first.toString() }
        assertTrue(second.all { it.exceptionOrNull() is EmailCodeError.ResendTooSoon }) { second.toString() }
        assertTrue(third.all { it.isSuccess }) { third.toString() }
    }

    @Test
    fun `should keep serving other recoveries after one lookup failed`() = runUnitTest {
        given()
        val fixture = SutFixture(this)
        val failing = "failing@example.com"
        coEvery { fixture.userClient.getUserByEmail(failing) } returns
            Result.failure(object : BusinessError(500, 1, "down") {})

        whenn()
        val failed = fixture.sut.invoke(failing, Language.EN)
        runCurrent()
        fixture.sut.invoke(EMAIL, Language.EN)
        runCurrent()

        then()
        assertTrue(failed.isSuccess) { failed.toString() }
        assertEquals(listOf(EMAIL), fixture.mailbox.sent.map { it.to })
    }

    @Test
    fun `should reject a malformed email`() = runUnitTest {
        given()
        val fixture = SutFixture(this)

        whenn()
        val result = fixture.sut.invoke("not-an-email", Language.EN)

        then()
        assertTrue(result.exceptionOrNull() is StartAccountRecovery.Error.InvalidEmailFormat) { result.toString() }
    }

    @Test
    fun `should reject the placeholder address of a Telegram account`() = runUnitTest {
        given()
        val fixture = SutFixture(this)

        whenn()
        val result = fixture.sut.invoke(PlaceholderEmail.forTelegramUser(42), Language.EN)

        then()
        assertTrue(result.exceptionOrNull() is StartAccountRecovery.Error.EmailDomainUnsupported) { result.toString() }
    }

    private companion object {
        const val EMAIL = "jane@example.com"
    }
}
