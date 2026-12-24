package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.authentication.entity.RecoveryNotice
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AuthEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AnnounceAccountRecoveryImplTest {

    private class SutFixture {
        val accountDataSource = mockk<AccountDataSource>()
        val eventProducer = mockk<StandardEventProducer>()
        val transactionManager = mockk<TransactionManager> { mockTransaction() }
        val restartedUntil = mutableMapOf<Uuid, Instant>()
        val notices = mutableListOf<AuthEvent.AccountRecoveryOpened>()
        val sentInTransaction = mutableListOf<Boolean>()
        val sut = AnnounceAccountRecoveryImpl(accountDataSource, eventProducer, transactionManager)

        init {
            coEvery { accountDataSource.announceRecovery(any(), any()) } answers {
                restartedUntil[firstArg()] = secondArg()
            }
            coEvery { eventProducer.send(any<AuthEvent.AccountRecoveryOpened>(), any()) } coAnswers {
                notices += firstArg<AuthEvent.AccountRecoveryOpened>()
                sentInTransaction += transactionManager.isInTransaction()
            }
        }

        fun requested(vararg accounts: Authentication) {
            coEvery { accountDataSource.getRequestedRecoveryNotices(any()) } returns accounts.map { it.id }
            accounts.forEach { account ->
                coEvery { accountDataSource.getAuthRecordByIdForUpdate(account.id) } returns account
            }
        }
    }

    private fun requestedAccount(allowedUntil: Instant? = Clock.System.now() + 3.days): Authentication {
        return Authentication.stub(recoveryAllowedUntil = allowedUntil, recoveryNotice = RecoveryNotice.REQUESTED)
    }

    @Test
    fun `should restart the 7 days and tell the user the new end`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val account = requestedAccount()
        fixture.requested(account)
        val startedAt = Clock.System.now()

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess) { result.toString() }
        val until = fixture.restartedUntil.getValue(account.id)
        assertTrue(until in (startedAt + 7.days)..(Clock.System.now() + 7.days)) { "$until" }
        val notice = fixture.notices.single()
        assertEquals(account.userId to until, notice.userId to notice.allowedUntil)
        assertEquals(listOf(true), fixture.sentInTransaction)
    }

    @Test
    fun `should open recovery again when the first 7 days ran out before the notice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val account = requestedAccount(allowedUntil = Clock.System.now() - 1.minutes)
        fixture.requested(account)

        whenn()
        fixture.sut().getOrThrow()

        then()
        assertEquals(setOf(account.id), fixture.restartedUntil.keys)
        assertEquals(1, fixture.notices.size)
    }

    @Test
    fun `should leave out an account that recovered, was announced or was deleted since it was listed`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val open = Clock.System.now() + 3.days
            val recovered = Authentication.stub(recoveryNotice = RecoveryNotice.DONE)
            val closedByStaff = requestedAccount(allowedUntil = null)
            val announced = Authentication.stub(recoveryAllowedUntil = open, recoveryNotice = RecoveryNotice.DONE)
            val deleted = requestedAccount()
            fixture.requested(recovered, closedByStaff, announced, deleted)
            coEvery { fixture.accountDataSource.getAuthRecordByIdForUpdate(deleted.id) } returns null

            whenn()
            val result = fixture.sut()

            then()
            assertTrue(result.isSuccess) { result.toString() }
            assertTrue(fixture.notices.isEmpty())
            assertTrue(fixture.restartedUntil.isEmpty())
        }

    @Test
    fun `should tell the others when one account fails, and report the failure`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val failing = requestedAccount()
        val healthy = requestedAccount()
        val error = RuntimeException("deadlock")
        fixture.requested(failing, healthy)
        coEvery { fixture.accountDataSource.getAuthRecordByIdForUpdate(failing.id) } throws error

        whenn()
        val result = fixture.sut()

        then()
        assertSame(error, result.exceptionOrNull())
        assertEquals(listOf(healthy.userId), fixture.notices.map { it.userId })
    }

    @Test
    fun `should do nothing when no notice was requested`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.requested()

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.eventProducer.send(any<AuthEvent.AccountRecoveryOpened>(), any()) }
    }
}
