package com.bookk.auth.domain.impl.operation

import com.bookk.auth.domain.api.delete_account.entity.DeletionRequest
import com.bookk.auth.domain.api.delete_account.entity.PendingAccountDeletion
import com.bookk.auth.domain.api.delete_account.entity.RequestedAccountDeletion
import com.bookk.auth.domain.datasource.AccountDeletionDataSource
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class HandleRequestedAccountDeletionsImplTest {

    private class SutFixture {
        val accountDeletionDataSource = mockk<AccountDeletionDataSource>()
        val eventProducer = mockk<StandardEventProducer>()
        val transactionManager = mockk<TransactionManager> { mockTransaction() }
        val scheduled = mutableMapOf<Uuid, Instant>()
        val cancelled = mutableListOf<Uuid>()
        val cleared = mutableListOf<Uuid>()
        val events = mutableListOf<AuthEvent>()
        val sentInTransaction = mutableListOf<Boolean>()
        val sut = HandleRequestedAccountDeletionsImpl(
            accountDeletionDataSource,
            AccountDeletionScheduler(accountDeletionDataSource, eventProducer),
            transactionManager,
        )

        init {
            coEvery { accountDeletionDataSource.get(any()) } returns null
            coEvery { accountDeletionDataSource.schedule(any(), any(), any()) } answers {
                scheduled[firstArg()] = thirdArg()
            }
            coEvery { accountDeletionDataSource.cancel(any()) } answers {
                cancelled += firstArg<Uuid>()
                true
            }
            coEvery { accountDeletionDataSource.clearRequest(any()) } answers {
                cleared += firstArg<Uuid>()
            }
            coEvery { eventProducer.send(any<AuthEvent.AccountDeletionScheduled>(), any()) } coAnswers {
                record(firstArg<AuthEvent.AccountDeletionScheduled>())
            }
            coEvery { eventProducer.send(any<AuthEvent.AccountDeletionCancelled>(), any()) } coAnswers {
                record(firstArg<AuthEvent.AccountDeletionCancelled>())
            }
        }

        private suspend fun record(event: AuthEvent) {
            events += event
            sentInTransaction += transactionManager.isInTransaction()
        }

        fun requested(vararg requests: RequestedAccountDeletion) {
            coEvery { accountDeletionDataSource.getRequested(any()) } returns requests.map { it.authId }
            requests.forEach { request ->
                coEvery { accountDeletionDataSource.getRequestForUpdate(request.authId) } returns request
            }
        }
    }

    @Test
    fun `should schedule a requested deletion 7 days ahead and tell the user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = RequestedAccountDeletion.stub(request = DeletionRequest.SCHEDULE)
        fixture.requested(request)
        val startedAt = Clock.System.now()

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess) { result.toString() }
        val deletesAt = fixture.scheduled.getValue(request.authId)
        assertTrue(deletesAt in (startedAt + 7.days)..(Clock.System.now() + 7.days)) { "$deletesAt" }
        val event = fixture.events.single() as AuthEvent.AccountDeletionScheduled
        assertEquals(request.userId to deletesAt, event.userId to event.deletesAt)
        assertFalse(event.reminder)
        assertEquals(listOf(true), fixture.sentInTransaction)
        assertEquals(listOf(request.authId), fixture.cleared)
    }

    @Test
    fun `should keep the date of a deletion the user asked for in the meantime`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = RequestedAccountDeletion.stub(request = DeletionRequest.SCHEDULE)
        fixture.requested(request)
        coEvery { fixture.accountDeletionDataSource.get(request.authId) } returns
            PendingAccountDeletion.stub(authId = request.authId)

        whenn()
        fixture.sut().getOrThrow()

        then()
        assertTrue(fixture.scheduled.isEmpty() && fixture.events.isEmpty())
        assertEquals(listOf(request.authId), fixture.cleared)
    }

    @Test
    fun `should cancel a deletion and tell the user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = RequestedAccountDeletion.stub(request = DeletionRequest.CANCEL)
        fixture.requested(request)

        whenn()
        fixture.sut().getOrThrow()

        then()
        assertEquals(listOf(request.authId), fixture.cancelled)
        assertEquals(request.userId, (fixture.events.single() as AuthEvent.AccountDeletionCancelled).userId)
        assertEquals(listOf(true), fixture.sentInTransaction)
        assertEquals(listOf(request.authId), fixture.cleared)
    }

    @Test
    fun `should tell nobody when the user cancelled first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val request = RequestedAccountDeletion.stub(request = DeletionRequest.CANCEL)
        fixture.requested(request)
        coEvery { fixture.accountDeletionDataSource.cancel(request.authId) } returns false

        whenn()
        fixture.sut().getOrThrow()

        then()
        assertTrue(fixture.events.isEmpty())
        assertEquals(listOf(request.authId), fixture.cleared)
    }

    @Test
    fun `should schedule nothing while the account is on hold but still cancel`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val held = RequestedAccountDeletion.stub(request = DeletionRequest.SCHEDULE, deletionHold = true)
        val kept = RequestedAccountDeletion.stub(request = DeletionRequest.CANCEL, deletionHold = true)
        fixture.requested(held, kept)

        whenn()
        fixture.sut().getOrThrow()

        then()
        assertTrue(fixture.scheduled.isEmpty())
        assertEquals(listOf(kept.authId), fixture.cancelled)
        assertEquals(listOf(kept.authId), fixture.cleared)
    }

    @Test
    fun `should leave out an account that is gone or no longer requested since it was listed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val gone = RequestedAccountDeletion.stub(request = DeletionRequest.SCHEDULE)
        val withdrawn = RequestedAccountDeletion.stub(request = DeletionRequest.NONE)
        fixture.requested(gone, withdrawn)
        coEvery { fixture.accountDeletionDataSource.getRequestForUpdate(gone.authId) } returns null

        whenn()
        fixture.sut().getOrThrow()

        then()
        assertTrue(fixture.scheduled.isEmpty() && fixture.cancelled.isEmpty())
        assertTrue(fixture.events.isEmpty() && fixture.cleared.isEmpty())
    }

    @Test
    fun `should handle the others when one account fails, and report the failure`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val failing = RequestedAccountDeletion.stub(request = DeletionRequest.SCHEDULE)
        val healthy = RequestedAccountDeletion.stub(request = DeletionRequest.SCHEDULE)
        val error = RuntimeException("deadlock")
        fixture.requested(failing, healthy)
        coEvery { fixture.accountDeletionDataSource.getRequestForUpdate(failing.authId) } throws error

        whenn()
        val result = fixture.sut()

        then()
        assertSame(error, result.exceptionOrNull())
        assertEquals(setOf(healthy.authId), fixture.scheduled.keys)
    }

    @Test
    fun `should do nothing when nothing was requested`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.requested()

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.accountDeletionDataSource.getRequestForUpdate(any()) }
    }
}
