package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.RefreshSubscription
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
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant

internal class RefreshSubscriptionImplTest {

    private class SutFixture {
        val source = SubscriptionSource.APP_STORE
        val sourceId = SourceSubscriptionId("1000")
        val owner = SubscriptionOwner.stub()
        val readAt = Instant.parse("2027-01-15T10:00:00Z")
        val stored = StoredSubscription(owner.userId, Subscription.stub(), readAt)
        val state = StoreSubscription.stub(purchaseAccountId = owner.purchaseAccountId)
        val reading = StoreReading.Found(state, readAt)
        val stores = mockk<SubscriptionStores> {
            coEvery { read(source, sourceId) } returns reading
        }
        val subscriptionDataSource = mockk<SubscriptionDataSource> {
            coEvery { find(source, sourceId) } returns stored
        }
        val subscriptionOwnerDataSource = mockk<SubscriptionOwnerDataSource> {
            coEvery { getForUpdate(owner.userId) } returns owner
            coEvery { findUserId(owner.purchaseAccountId) } returns owner.userId
        }
        val recorder = mockk<SubscriptionRecorder>(relaxUnitFun = true)
        val acknowledger = mockk<PurchaseAcknowledger> {
            coEvery { acknowledge(any(), any(), any()) } returns Result.success(Unit)
        }
        val transactionManager = mockk<TransactionManager>().apply { mockTransaction() }
        val sut = RefreshSubscriptionImpl(
            stores,
            subscriptionDataSource,
            subscriptionOwnerDataSource,
            SubscriptionBuyers(subscriptionDataSource, subscriptionOwnerDataSource),
            recorder,
            acknowledger,
            transactionManager,
        )

        fun verifyNothingRecorded() {
            coVerify(exactly = 0) {
                recorder.record(any(), any(), any(), any(), any())
                acknowledger.acknowledge(any(), any(), any())
            }
        }
    }

    @Test
    fun `should record the store's current state for the owner of the stored subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            with(fixture) { recorder.record(owner, source, sourceId, reading, stored) }
            with(fixture) { acknowledger.acknowledge(source, sourceId, state) }
        }
    }

    @Test
    fun `should fail so that the acknowledgement is tried again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.acknowledger.acknowledge(any(), any(), any()) } returns
            Result.failure(IllegalStateException())

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.exceptionOrNull() is RefreshSubscription.Error.StoreUnavailable)
        coVerify(exactly = 1) { fixture.recorder.record(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `should record a purchase whose notification came before the app sent it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.subscriptionDataSource.find(any(), any()) } returns null

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            with(fixture) { recorder.record(owner, source, sourceId, reading, null) }
        }
    }

    @Test
    fun `should record a plan change without an account id for the owner of the old plan`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val replacedId = SourceSubscriptionId("999")
        val state = StoreSubscription.stub(purchaseAccountId = null, replacedSourceId = replacedId)
        val reading = StoreReading.Found(state, fixture.readAt)
        coEvery { fixture.stores.read(any(), any()) } returns reading
        coEvery { fixture.subscriptionDataSource.find(fixture.source, fixture.sourceId) } returns null
        coEvery { fixture.subscriptionDataSource.find(fixture.source, replacedId) } returns fixture.stored

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            with(fixture) { recorder.record(owner, source, sourceId, reading, null) }
        }
    }

    @Test
    fun `should accept a notification about a purchase that is not paid yet`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.stores.read(any(), any()) } returns StoreReading.Pending

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.isSuccess)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should have the store send the notification again while the product is unknown`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.stores.read(any(), any()) } returns StoreReading.ProductUnknown

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.exceptionOrNull() is RefreshSubscription.Error.StoreUnavailable)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should accept and drop a notification about nobody's subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.subscriptionDataSource.find(any(), any()) } returns null
        coEvery { fixture.subscriptionOwnerDataSource.findUserId(any()) } returns null

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.isSuccess)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should record nothing for an owner erased meanwhile`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.subscriptionOwnerDataSource.getForUpdate(any()) } returns null

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.isSuccess)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should keep what is stored when the store no longer knows the subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.stores.read(any(), any()) } returns StoreReading.Unknown

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.isSuccess)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should fail so that the store sends the notification again when it can't be read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.stores.read(any(), any()) } returns StoreReading.Unavailable

        whenn()
        val result = fixture.sut(fixture.source, fixture.sourceId)

        then()
        assertTrue(result.exceptionOrNull() is RefreshSubscription.Error.StoreUnavailable)
        fixture.verifyNothingRecorded()
    }
}
