package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.datasource.SourceReference
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class CheckOverdueSubscriptionsImplTest {

    private class SutFixture {
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val subscriptionDataSource = mockk<SubscriptionDataSource>()
        val refreshSubscription = mockk<RefreshSubscription>()
        val transactionManager = mockk<TransactionManager>()
        val clock = mockk<Clock> { every { now() } returns now }
        val sut = CheckOverdueSubscriptionsImpl(
            subscriptionDataSource,
            refreshSubscription,
            transactionManager,
            clock,
        )

        fun overdue(vararg ids: Uuid) {
            transactionManager.mockTransaction()
            coEvery {
                subscriptionDataSource.getOverdueIds(now - 30.days, recoverableSince = now - 62.days, now)
            } returns ids.toList()
            ids.forEach { coEvery { subscriptionDataSource.findSourceReference(it) } returns referenceOf(it) }
        }

        fun referenceOf(id: Uuid): SourceReference {
            return SourceReference(SubscriptionSource.APP_STORE, SourceSubscriptionId("$id"))
        }

        fun verifyRefreshedOnce(id: Uuid) {
            val reference = referenceOf(id)
            coVerify(exactly = 1) { refreshSubscription(reference.source, reference.sourceId) }
        }
    }

    @Test
    fun `should read every overdue subscription from its store outside a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ids = List(2) { Uuid.random() }
        fixture.overdue(*ids.toTypedArray())
        val openTransactions = mutableListOf<Boolean>()
        coEvery { fixture.refreshSubscription(any(), any()) } coAnswers {
            openTransactions += fixture.transactionManager.isInTransaction()
            Result.success(Unit)
        }

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        assertEquals(listOf(false, false), openTransactions)
        ids.forEach { fixture.verifyRefreshedOnce(it) }
    }

    @Test
    fun `should go on with the others when a store can't be reached`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ids = List(2) { Uuid.random() }
        fixture.overdue(*ids.toTypedArray())
        coEvery { fixture.refreshSubscription(any(), any()) } returnsMany
            listOf(Result.failure(RefreshSubscription.Error.StoreUnavailable()), Result.success(Unit))

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.exceptionOrNull() is RefreshSubscription.Error.StoreUnavailable)
        ids.forEach { fixture.verifyRefreshedOnce(it) }
    }

    @Test
    fun `should go on with the others when a stored id can't be opened`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val (unreadable, readable) = List(2) { Uuid.random() }
        val error = IllegalStateException()
        fixture.overdue(unreadable, readable)
        coEvery { fixture.subscriptionDataSource.findSourceReference(unreadable) } throws error
        coEvery { fixture.refreshSubscription(any(), any()) } returns Result.success(Unit)

        whenn()
        val result = fixture.sut()

        then()
        assertSame(error, result.exceptionOrNull())
        fixture.verifyRefreshedOnce(readable)
    }

    @Test
    fun `should skip a subscription erased in the meantime`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val erased = Uuid.random()
        fixture.overdue(erased)
        coEvery { fixture.subscriptionDataSource.findSourceReference(erased) } returns null

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.refreshSubscription(any(), any()) }
    }
}
