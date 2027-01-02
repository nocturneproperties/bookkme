package com.bookk.billing.domain.impl.recording

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.impl.store.SubscriptionStores
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class PurchaseAcknowledgerTest {

    private class SutFixture {
        val source = SubscriptionSource.GOOGLE_PLAY
        val sourceId = SourceSubscriptionId("purchase-token")
        val awaiting = StoreSubscription.stub(awaitsAcknowledgement = true)
        val stores = mockk<SubscriptionStores>()
        val subscriptionDataSource = mockk<SubscriptionDataSource>(relaxUnitFun = true)
        val transactionManager = mockk<TransactionManager>().apply { mockTransaction() }
        val sut = PurchaseAcknowledger(stores, subscriptionDataSource, transactionManager)
    }

    @Test
    fun `should acknowledge the purchase outside a transaction and then remember it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val openTransactions = mutableListOf<Boolean>()
        coEvery { fixture.stores.acknowledge(any(), any(), any()) } coAnswers {
            openTransactions += fixture.transactionManager.isInTransaction()
            Result.success(Unit)
        }

        whenn()
        val result = with(fixture) { sut.acknowledge(source, sourceId, awaiting) }

        then()
        assertTrue(result.isSuccess)
        assertEquals(listOf(false), openTransactions)
        coVerify(exactly = 1) {
            with(fixture) { stores.acknowledge(source, sourceId, awaiting) }
            with(fixture) { subscriptionDataSource.markAcknowledged(source, sourceId) }
        }
    }

    @Test
    fun `should leave a purchase alone that awaits no acknowledgement`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = with(fixture) { sut.acknowledge(source, sourceId, StoreSubscription.stub()) }

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) {
            fixture.stores.acknowledge(any(), any(), any())
            fixture.subscriptionDataSource.markAcknowledged(any(), any())
        }
    }

    @Test
    fun `should keep a purchase waiting when the store fails, and log it without the token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val error = IllegalStateException("POST https://store/tokens/purchase-token timed out")
        coEvery { fixture.stores.acknowledge(any(), any(), any()) } returns Result.failure(error)
        val log = CapturedLog(PurchaseAcknowledger::class.java.name)

        whenn()
        val result = log.use { with(fixture) { sut.acknowledge(source, sourceId, awaiting) } }

        then()
        assertTrue(result.isFailure)
        assertEquals(
            "GOOGLE_PLAY purchase could not be acknowledged: IllegalStateException",
            log.linesVisibleInProduction().single(),
        )
        coVerify(exactly = 0) { fixture.subscriptionDataSource.markAcknowledged(any(), any()) }
    }
}
