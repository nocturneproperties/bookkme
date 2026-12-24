package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.identification.entity.PasskeyCredential
import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryAttempt
import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryFinishRequest
import com.bookk.auth.domain.api.recovery.operation.FinishAccountRecovery
import com.bookk.auth.domain.api.registration.operation.FinishPasskeyRegistration
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.auth.domain.api.token.operation.GenerateAuthToken
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.auth.domain.datasource.AccountRecoveryDataSource
import com.bookk.auth.domain.datasource.DeviceDataSource
import com.bookk.auth.domain.impl.operation.DeviceSignIn
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AuthEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

internal class FinishAccountRecoveryImplTest {

    private class SutFixture {
        val accountRecoveryDataSource = mockk<AccountRecoveryDataSource>()
        val finishPasskeyRegistration = mockk<FinishPasskeyRegistration>(relaxUnitFun = true)
        val accountDataSource = mockk<AccountDataSource>(relaxUnitFun = true)
        val deviceDataSource = mockk<DeviceDataSource>(relaxUnitFun = true)
        val generateAuthToken = mockk<GenerateAuthToken>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val transactionManager = mockk<TransactionManager> { mockTransaction() }
        val sut = FinishAccountRecoveryImpl(
            accountRecoveryDataSource,
            finishPasskeyRegistration,
            accountDataSource,
            DeviceSignIn(deviceDataSource, generateAuthToken, eventProducer),
            eventProducer,
            transactionManager,
        )
        val allowedUntil = Clock.System.now() + 2.days
        val account = Authentication.stub(recoveryAllowedUntil = allowedUntil)
        val request = AccountRecoveryFinishRequest.stub()
        val passkey = PasskeyCredential.stub(authInfo = account)
        val tokens = AuthTokens("access", "refresh")

        init {
            coEvery { accountRecoveryDataSource.getAttempt(request.requestId) } returns
                AccountRecoveryAttempt(account.id, allowedUntil)
            coEvery { finishPasskeyRegistration.verifyRequest(request) } returns Result.success(passkey)
            coEvery { accountDataSource.getAuthRecordByIdForUpdate(account.id) } returns account
            coEvery { deviceDataSource.insertDevice(any(), any(), any(), any()) } returns Uuid.random()
            coEvery { generateAuthToken(any()) } returns Result.success(tokens)
        }

        fun verifyNothingChanged() {
            coVerify(exactly = 0) {
                finishPasskeyRegistration.attachOwner(any(), any())
                accountDataSource.closeRecovery(any())
                generateAuthToken(any())
                eventProducer.send(any<AuthEvent.AccountRecovered>(), any())
            }
        }
    }

    @Test
    fun `should add the passkey, close the recovery and sign the device in`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.UK)

        then()
        assertEquals(fixture.tokens, result.getOrThrow())
        val device = fixture.request.deviceInfo
        coVerifyOrder {
            fixture.accountDataSource.getAuthRecordByIdForUpdate(fixture.account.id)
            fixture.finishPasskeyRegistration.attachOwner(fixture.account.id, fixture.passkey)
            fixture.accountDataSource.closeRecovery(fixture.account.id)
            fixture.deviceDataSource.insertDevice(
                fixture.account.id,
                device.deviceUUID,
                device.deviceName,
                Language.UK,
            )
            fixture.generateAuthToken(
                match<GenerateAuthToken.Source.InitialAuthentication> {
                    it.authId == fixture.account.id && it.deviceUUID == device.deviceUUID
                },
            )
        }
    }

    @Test
    fun `should keep the earlier passkeys and leave the other devices signed in`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.sut.invoke(fixture.request, Language.EN).getOrThrow()

        then()
        coVerify(exactly = 1) { fixture.finishPasskeyRegistration.attachOwner(fixture.account.id, fixture.passkey) }
        coVerify(exactly = 0) {
            fixture.deviceDataSource.deleteTokenFromDevice(any())
            fixture.eventProducer.send(any<AuthEvent.DeviceSignedOut>(), any())
        }
    }

    @Test
    fun `should announce the recovery inside the transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sentInTransaction = mutableListOf<Boolean>()
        coEvery {
            fixture.eventProducer.send(match<AuthEvent.AccountRecovered> { it.userId == fixture.account.userId }, any())
        } coAnswers { sentInTransaction += fixture.transactionManager.isInTransaction() }

        whenn()
        fixture.sut.invoke(fixture.request, Language.EN).getOrThrow()

        then()
        assertEquals(listOf(true), sentInTransaction)
    }

    @Test
    fun `should refuse a recovery that expired, was used up or was opened anew since the code`() = runUnitTest {
        given()
        val now = Clock.System.now()
        val accounts = listOf(
            null,
            Authentication.stub(recoveryAllowedUntil = null),
            Authentication.stub(recoveryAllowedUntil = now + 5.days),
        )
        val changed = accounts.map { account ->
            SutFixture().apply {
                coEvery { accountDataSource.getAuthRecordByIdForUpdate(this@apply.account.id) } returns account
            }
        }
        val expired = SutFixture().apply {
            val past = now - 1.minutes
            coEvery { accountRecoveryDataSource.getAttempt(request.requestId) } returns
                AccountRecoveryAttempt(account.id, past)
            coEvery { accountDataSource.getAuthRecordByIdForUpdate(account.id) } returns
                account.copy(recoveryAllowedUntil = past)
        }
        val fixtures = changed + expired

        whenn()
        val results = fixtures.map { it.sut.invoke(it.request, Language.EN) }

        then()
        assertTrue(results.all { it.exceptionOrNull() is FinishAccountRecovery.Error.RecoveryNotOpen }) {
            results.toString()
        }
        fixtures.forEach { it.verifyNothingChanged() }
    }

    @Test
    fun `should refuse a passkey challenge that was not issued for a recovery`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.accountRecoveryDataSource.getAttempt(fixture.request.requestId) } returns null

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.EN)

        then()
        assertTrue(result.exceptionOrNull() is FinishPasskeyRegistration.Error.ChallengeWindowExpired) {
            result.toString()
        }
        coVerify(exactly = 0) { fixture.finishPasskeyRegistration.verifyRequest(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a passkey that fails verification without opening a transaction`() = runUnitTest {
        given()
        val failures = listOf(
            FinishPasskeyRegistration.Error.VerificationFailed(),
            FinishPasskeyRegistration.Error.ChallengeWindowExpired(),
        )
        val fixtures = failures.map { failure ->
            SutFixture().apply {
                coEvery { finishPasskeyRegistration.verifyRequest(request) } returns Result.failure(failure)
            }
        }

        whenn()
        val results = fixtures.map { it.sut.invoke(it.request, Language.EN) }

        then()
        assertEquals(failures, results.map { it.exceptionOrNull() })
        fixtures.forEach { it.verifyNothingChanged() }
    }

    @Test
    fun `should fail when the device can't be signed in so the transaction keeps recovery open`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.generateAuthToken(any()) } returns
            Result.failure(GenerateAuthToken.Error.InvalidCredentials())

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.EN)

        then()
        assertTrue(result.exceptionOrNull() is GenerateAuthToken.Error.InvalidCredentials) { result.toString() }
    }
}
