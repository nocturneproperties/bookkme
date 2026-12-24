package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryAttempt
import com.bookk.auth.domain.api.registration.entity.RegistrationChallengeResponse
import com.bookk.auth.domain.api.registration.operation.StartPasskeyRegistration
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.auth.domain.datasource.AccountRecoveryDataSource
import com.bookk.auth.domain.impl.email.EmailPurpose
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.user.client.UserClient
import com.bookk.server.user.client.api.UserSnapshot
import com.bookk.user.domain.api.operation.GetUserByEmail
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.email.EmailCodeError
import library.email.EmailContent
import library.email.PreparedEmailCode
import library.email.test.EmailTestMailbox
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

internal class GetAccountRecoveryChallengeImplTest {

    private class SutFixture {
        val userClient = mockk<UserClient>()
        val accountDataSource = mockk<AccountDataSource>()
        val transactionManager = mockk<TransactionManager> { mockTransaction() }
        val startPasskeyRegistration = mockk<StartPasskeyRegistration>()
        val accountRecoveryDataSource = mockk<AccountRecoveryDataSource>(relaxUnitFun = true)
        val mailbox = EmailTestMailbox()
        val sut = GetAccountRecoveryChallengeImpl(
            mailbox.redeemer,
            RecoverableAccounts(userClient, accountDataSource, transactionManager),
            startPasskeyRegistration,
            accountRecoveryDataSource,
        )
        val user = UserSnapshot.stub(name = "Jane", lastName = "Smith", email = EMAIL)
        val allowedUntil = Clock.System.now() + 2.days
        val account = Authentication.stub(userId = user.id, recoveryAllowedUntil = allowedUntil)
        val challenge = RegistrationChallengeResponse.stub()

        init {
            coEvery { userClient.getUserByEmail(EMAIL) } returns Result.success(user)
            coEvery { accountDataSource.getAuthRecordByUserId(user.id) } returns account
            coEvery { startPasskeyRegistration(any(), any()) } returns Result.success(challenge)
        }

        suspend fun prepareCode(): PreparedEmailCode {
            return mailbox.issuer.prepare(EMAIL, EmailPurpose.ACCOUNT_RECOVERY).getOrThrow().also {
                rememberOpening(it, AccountRecoveryAttempt(account.id, allowedUntil))
            }
        }

        fun rememberOpening(prepared: PreparedEmailCode, opening: AccountRecoveryAttempt?) {
            val id = prepared.verification.verificationId.toString()
            coEvery { accountRecoveryDataSource.getAttempt(id) } returns opening
        }

        suspend fun redeem(prepared: PreparedEmailCode, code: String = prepared.code) =
            sut.invoke(prepared.verification.verificationId, code)
    }

    @Test
    fun `should return a passkey challenge for the account's own handle`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.redeem(fixture.prepareCode())

        then()
        assertEquals(fixture.challenge, result.getOrThrow())
        coVerify(exactly = 1) { fixture.startPasskeyRegistration(fixture.account.uuid, "Jane Smith") }
    }

    @Test
    fun `should remember which account and opening the challenge belongs to`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.redeem(fixture.prepareCode())

        then()
        val attempt = AccountRecoveryAttempt(fixture.account.id, fixture.allowedUntil)
        coVerify(exactly = 1) {
            fixture.accountRecoveryDataSource.saveAttempt(fixture.challenge.requestId, attempt)
        }
    }

    @Test
    fun `should answer a right code for a closed or unknown account like a wrong code`() = runUnitTest {
        given()
        val now = Clock.System.now()
        val unknown = SutFixture().apply {
            coEvery { userClient.getUserByEmail(EMAIL) } returns Result.failure(GetUserByEmail.Error.UserNotFound())
        }
        val closed = listOf(
            null,
            Authentication.stub(recoveryAllowedUntil = null),
            Authentication.stub(recoveryAllowedUntil = now - 1.minutes),
            Authentication.stub(recoveryAllowedUntil = now + 1.days, demoExpiresAt = now + 1.days),
        ).map { account ->
            SutFixture().apply { coEvery { accountDataSource.getAuthRecordByUserId(user.id) } returns account }
        }
        val fixtures = closed + unknown

        whenn()
        val results = fixtures.map { it.redeem(it.prepareCode()) }

        then()
        assertTrue(results.all { it.exceptionOrNull() is EmailCodeError.Invalid }) { results.toString() }
        fixtures.forEach { coVerify(exactly = 0) { it.startPasskeyRegistration(any(), any()) } }
    }

    @Test
    fun `should refuse a code from before recovery was opened or from an earlier opening`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val beforeOpening = fixture.prepareCode().also { fixture.rememberOpening(it, opening = null) }
        val earlier = SutFixture()
        val earlierOpening = earlier.prepareCode().also {
            val opening = AccountRecoveryAttempt(earlier.account.id, earlier.allowedUntil - 1.days)
            earlier.rememberOpening(it, opening)
        }

        whenn()
        val results = listOf(fixture.redeem(beforeOpening), earlier.redeem(earlierOpening))

        then()
        assertTrue(results.all { it.exceptionOrNull() is EmailCodeError.Invalid }) { results.toString() }
        listOf(fixture, earlier).forEach { coVerify(exactly = 0) { it.startPasskeyRegistration(any(), any()) } }
    }

    @Test
    fun `should end the verification of a closed account after too many codes like any other`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.accountDataSource.getAuthRecordByUserId(fixture.user.id) } returns Authentication.stub()
        val prepared = fixture.prepareCode()

        whenn()
        val attempts = List(6) { fixture.redeem(prepared).exceptionOrNull() }

        then()
        assertTrue(attempts.take(5).all { it is EmailCodeError.Invalid }) { attempts.toString() }
        assertTrue(attempts.last() is EmailCodeError.AttemptsExceeded) { attempts.toString() }
    }

    @Test
    fun `should refuse a wrong code without looking the account up`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val prepared = fixture.prepareCode()
        val wrongCode = if (prepared.code == "000000") "000001" else "000000"

        whenn()
        val result = fixture.redeem(prepared, wrongCode)

        then()
        assertTrue(result.exceptionOrNull() is EmailCodeError.Invalid) { result.toString() }
        coVerify(exactly = 0) { fixture.userClient.getUserByEmail(any()) }
    }

    @Test
    fun `should refuse a code that was already redeemed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val prepared = fixture.prepareCode()
        fixture.redeem(prepared).getOrThrow()

        whenn()
        val result = fixture.redeem(prepared)

        then()
        assertTrue(result.exceptionOrNull() is EmailCodeError.Expired) { result.toString() }
    }

    @Test
    fun `should refuse a code issued for sign-up, email change or demo upgrade`() = runUnitTest {
        given()
        val purposes = listOf(EmailPurpose.SIGN_UP, EmailPurpose.EMAIL_CHANGE, EmailPurpose.DEMO_UPGRADE)

        whenn()
        val prepared = purposes.map { purpose ->
            val fixture = SutFixture()
            fixture.redeem(fixture.mailbox.issuer.prepare(EMAIL, purpose).getOrThrow())
        }
        val issued = purposes.map { purpose ->
            val fixture = SutFixture()
            val started = fixture.mailbox.issuer
                .issue(EMAIL, purpose, Uuid.random()) { EmailContent.stub(textBody = it) }
                .getOrThrow()
            fixture.sut.invoke(started.verificationId, fixture.mailbox.codeSentTo(EMAIL))
        }

        then()
        assertTrue(prepared.all { it.exceptionOrNull() is EmailCodeError.Invalid }) { prepared.toString() }
        assertTrue(issued.all { it.exceptionOrNull() is EmailCodeError.Expired }) { issued.toString() }
    }

    @Test
    fun `should keep the code usable when the user service is down`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val prepared = fixture.prepareCode()
        val outage = object : BusinessError(500, 1, "down") {}
        coEvery { fixture.userClient.getUserByEmail(EMAIL) } returnsMany
            listOf(Result.failure(outage), Result.success(fixture.user))

        whenn()
        val failed = fixture.redeem(prepared)
        val retried = fixture.redeem(prepared)

        then()
        assertSame(outage, failed.exceptionOrNull())
        assertTrue(retried.isSuccess) { retried.toString() }
    }

    private companion object {
        const val EMAIL = "jane@example.com"
    }
}
