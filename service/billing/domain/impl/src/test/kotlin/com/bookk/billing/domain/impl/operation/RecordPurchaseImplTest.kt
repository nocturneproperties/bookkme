package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.StoredSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwner
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.recording.PurchaseAcknowledger
import com.bookk.billing.domain.impl.recording.SubscriptionBuyers
import com.bookk.billing.domain.impl.recording.SubscriptionRecorder
import com.bookk.billing.domain.impl.store.StoreReading
import com.bookk.billing.domain.impl.store.SubscriptionStores
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class RecordPurchaseImplTest {

    private class SutFixture {
        val source = SubscriptionSource.APP_STORE
        val sourceId = SourceSubscriptionId("1000")
        val owner = SubscriptionOwner.stub()
        val readAt = Instant.parse("2027-01-15T10:00:00Z")
        val stores = mockk<SubscriptionStores>()
        val subscriptionDataSource = mockk<SubscriptionDataSource> {
            coEvery { find(source, sourceId) } returns null
        }
        val subscriptionOwnerDataSource = mockk<SubscriptionOwnerDataSource> {
            coEvery { getOrCreateForUpdate(owner.userId) } returns owner
            coEvery { findUserId(owner.purchaseAccountId) } returns owner.userId
        }
        val deletedUserDataSource = mockk<DeletedUserDataSource> {
            coEvery { isDeletedForShare(owner.userId) } returns false
        }
        val recorder = mockk<SubscriptionRecorder>(relaxUnitFun = true)
        val acknowledger = mockk<PurchaseAcknowledger> {
            coEvery { acknowledge(any(), any(), any()) } returns Result.success(Unit)
        }
        val transactionManager = mockk<TransactionManager>()
        val sut = RecordPurchaseImpl(
            stores,
            subscriptionDataSource,
            subscriptionOwnerDataSource,
            deletedUserDataSource,
            SubscriptionBuyers(subscriptionDataSource, subscriptionOwnerDataSource),
            recorder,
            acknowledger,
            transactionManager,
        )

        fun storeAnswers(purchaseAccountId: Uuid? = owner.purchaseAccountId): StoreReading.Found {
            val reading = StoreReading.Found(StoreSubscription.stub(purchaseAccountId = purchaseAccountId), readAt)
            coEvery { stores.read(source, sourceId) } returns reading
            transactionManager.mockTransaction()
            return reading
        }

        fun verifyNothingRecorded() {
            coVerify(exactly = 0) {
                recorder.record(any(), any(), any(), any(), any())
                acknowledger.acknowledge(any(), any(), any())
            }
        }
    }

    @Test
    fun `should record what the store reports for the buyer after locking them`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val reading = fixture.storeAnswers()

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.deletedUserDataSource.isDeletedForShare(fixture.owner.userId)
            fixture.subscriptionOwnerDataSource.getOrCreateForUpdate(fixture.owner.userId)
            fixture.subscriptionDataSource.find(fixture.source, fixture.sourceId)
            fixture.recorder.record(fixture.owner, fixture.source, fixture.sourceId, reading, null)
            fixture.acknowledger.acknowledge(fixture.source, fixture.sourceId, reading.state)
        }
    }

    @Test
    fun `should accept a recorded purchase whose acknowledgement has to be tried again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.storeAnswers()
        coEvery { fixture.acknowledger.acknowledge(any(), any(), any()) } returns
            Result.failure(IllegalStateException())

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should record a purchase without an account id or with one of an erased account`() = runUnitTest {
        given()
        val erasedAccountId = Uuid.random()
        val fixtures = listOf(null, erasedAccountId).map { accountId ->
            SutFixture().apply {
                storeAnswers(accountId)
                coEvery { subscriptionOwnerDataSource.findUserId(erasedAccountId) } returns null
            }
        }

        whenn()
        val results = fixtures.map { with(it) { sut(owner.userId, isDemo = false, source, sourceId) } }

        then()
        assertTrue(results.all { it.isSuccess })
        fixtures.forEach { coVerify(exactly = 1) { it.recorder.record(any(), any(), any(), any(), any()) } }
    }

    @Test
    fun `should refuse a purchase stored for another account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.storeAnswers(purchaseAccountId = null)
        val stored = StoredSubscription(Uuid.random(), Subscription.stub(), fixture.readAt)
        coEvery { fixture.subscriptionDataSource.find(fixture.source, fixture.sourceId) } returns stored

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }

        then()
        assertTrue(result.exceptionOrNull() is RecordPurchase.Error.PurchaseUsedByAnotherAccount)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should refuse a purchase bought by another account before that account sent it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val buyersAccountId = Uuid.random()
        fixture.storeAnswers(buyersAccountId)
        coEvery { fixture.subscriptionOwnerDataSource.findUserId(buyersAccountId) } returns Uuid.random()

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }

        then()
        assertTrue(result.exceptionOrNull() is RecordPurchase.Error.PurchaseUsedByAnotherAccount)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should refuse a plan change without an account id when another account owns the old plan`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val replacedId = SourceSubscriptionId("999")
        val state = StoreSubscription.stub(purchaseAccountId = null, replacedSourceId = replacedId)
        val replaced = StoredSubscription(Uuid.random(), Subscription.stub(), fixture.readAt)
        fixture.storeAnswers()
        coEvery { fixture.stores.read(any(), any()) } returns StoreReading.Found(state, fixture.readAt)
        coEvery { fixture.subscriptionDataSource.find(fixture.source, replacedId) } returns replaced

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }

        then()
        assertTrue(result.exceptionOrNull() is RecordPurchase.Error.PurchaseUsedByAnotherAccount)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should refuse a pending purchase and an unknown product without a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.stores.read(any(), any()) } returnsMany
            listOf(StoreReading.Pending, StoreReading.ProductUnknown)

        whenn()
        val (pending, unknown) = List(2) {
            with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }.exceptionOrNull()
        }

        then()
        assertTrue(pending is RecordPurchase.Error.PurchasePending)
        assertTrue(unknown is RecordPurchase.Error.ProductUnknown)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse the slower of two accounts that send one purchase together`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.storeAnswers()
        coEvery { fixture.recorder.record(any(), any(), any(), any(), any()) } throws
            Error.UniqueConstraintFailed("duplicate", IllegalStateException())

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }

        then()
        assertTrue(result.exceptionOrNull() is RecordPurchase.Error.PurchaseUsedByAnotherAccount)
    }

    @Test
    fun `should refuse a purchase the store does not know without a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.stores.read(any(), any()) } returns StoreReading.Unknown

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }

        then()
        assertTrue(result.exceptionOrNull() is RecordPurchase.Error.PurchaseNotFound)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should ask to try again when the store can't be read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.stores.read(any(), any()) } returns StoreReading.Unavailable

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }

        then()
        assertTrue(result.exceptionOrNull() is RecordPurchase.Error.StoreUnavailable)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should refuse a demo account without asking the store`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = true, source, sourceId) }

        then()
        assertTrue(result.exceptionOrNull() is RecordPurchase.Error.DemoRestricted)
        coVerify(exactly = 0) { fixture.stores.read(any(), any()) }
    }

    @Test
    fun `should record nothing for an erased user whose token still works`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.storeAnswers()
        coEvery { fixture.deletedUserDataSource.isDeletedForShare(fixture.owner.userId) } returns true

        whenn()
        val result = with(fixture) { sut(owner.userId, isDemo = false, source, sourceId) }

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.subscriptionOwnerDataSource.getOrCreateForUpdate(any()) }
        fixture.verifyNothingRecorded()
    }
}
