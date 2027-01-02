package com.bookk.billing.domain.impl.recording

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.datasource.StoredSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwner
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.datasource.SubscriptionStore
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.operation.RefreshSubscriptionImpl
import com.bookk.billing.domain.impl.store.SubscriptionStores
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.server.billing.client.api.event.BillingEvent
import io.mockk.coEvery
import io.mockk.mockk
import kotlin.time.Clock
import kotlin.time.Instant

internal class InMemoryBilling(store: SubscriptionStore, clock: Clock) {

    val purchaseAccountId get() = owner.purchaseAccountId
    val sent = mutableListOf<BillingEvent.EntitlementChanged>()

    private val stored = mutableMapOf<SourceSubscriptionId, StoredSubscription>()
    private var owner = SubscriptionOwner.stub()
    private val subscriptionDataSource = mockk<SubscriptionDataSource>(relaxUnitFun = true) {
        coEvery { find(store.source, any()) } answers { stored[secondArg<SourceSubscriptionId>()] }
        coEvery { getAll(any()) } answers { stored.values.map { it.subscription } }
        coEvery { create(any(), any(), any(), any(), any(), any()) } answers {
            save(thirdArg(), secondArg(), arg(3))
        }
        coEvery { update(any(), any(), any(), any()) } answers {
            val subscription = firstArg<Subscription>()
            val sourceId = stored.entries.single { it.value.subscription.id == subscription.id }.key
            save(sourceId, subscription, secondArg())
        }
    }
    private val subscriptionOwnerDataSource = mockk<SubscriptionOwnerDataSource> {
        coEvery { findUserId(any()) } returns null
        coEvery { findUserId(purchaseAccountId) } answers { owner.userId }
        coEvery { getForUpdate(any()) } answers { owner }
        coEvery { saveAnnounced(any(), any()) } answers { owner = owner.copy(announced = secondArg()) }
    }
    private val eventProducer = mockk<StandardEventProducer> {
        coEvery { send(capture(sent), any()) } returns Unit
    }
    private val stores = SubscriptionStores(listOf(store), clock)
    private val transactionManager = mockedTransactionManager()

    val refreshSubscription = RefreshSubscriptionImpl(
        stores,
        subscriptionDataSource,
        subscriptionOwnerDataSource,
        SubscriptionBuyers(subscriptionDataSource, subscriptionOwnerDataSource),
        SubscriptionRecorder(
            subscriptionDataSource,
            subscriptionOwnerDataSource,
            Entitlements(SubscriptionTiers.offered()),
            eventProducer,
            clock,
        ),
        PurchaseAcknowledger(stores, subscriptionDataSource, transactionManager),
        transactionManager,
    )

    fun subscription(sourceId: SourceSubscriptionId): Subscription {
        return stored.getValue(sourceId).subscription
    }

    private fun save(sourceId: SourceSubscriptionId, subscription: Subscription, readAt: Instant) {
        stored[sourceId] = StoredSubscription(owner.userId, subscription, readAt)
    }
}
