package com.bookk.billing.domain.impl.recording

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.datasource.StoredSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwner
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.store.StoreReading
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.server.billing.client.api.event.BillingEvent
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SubscriptionRecorder(
    private val subscriptionDataSource: SubscriptionDataSource,
    private val subscriptionOwnerDataSource: SubscriptionOwnerDataSource,
    private val entitlements: Entitlements,
    private val eventProducer: StandardEventProducer,
    private val clock: Clock,
) {

    suspend fun record(
        lockedOwner: SubscriptionOwner,
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
        reading: StoreReading.Found,
        stored: StoredSubscription?,
    ) {
        val isOutdated = stored != null && reading.readAt < stored.readAt
        if (isOutdated) return

        save(lockedOwner.userId, source, sourceId, reading, stored)
        endReplaced(lockedOwner.userId, source, reading)
        announceChange(lockedOwner)
    }

    private suspend fun save(
        userId: Uuid,
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
        reading: StoreReading.Found,
        stored: StoredSubscription?,
    ) {
        val id = stored?.subscription?.id ?: Uuid.random()
        val subscription = reading.state.toSubscription(id, source, endOf(reading, stored))
        if (stored == null) {
            subscriptionDataSource.create(
                userId,
                subscription,
                sourceId,
                reading.readAt,
                reading.state.recoverable,
                reading.state.awaitsAcknowledgement,
            )
        } else {
            subscriptionDataSource.update(
                subscription,
                reading.readAt,
                reading.state.recoverable,
                reading.state.awaitsAcknowledgement,
            )
        }
    }

    private fun endOf(reading: StoreReading.Found, stored: StoredSubscription?): Instant? {
        val state = reading.state
        if (state.status != SubscriptionStatus.EXPIRED) return null

        return state.endedAt ?: stored?.subscription?.endedAt ?: minOf(state.periodEndsAt, reading.readAt)
    }

    private suspend fun endReplaced(userId: Uuid, source: SubscriptionSource, reading: StoreReading.Found) {
        val replacedId = reading.state.replacedSourceId ?: return
        val replaced = subscriptionDataSource.find(source, replacedId) ?: return
        if (replaced.userId != userId || replaced.subscription.status == SubscriptionStatus.EXPIRED) return

        subscriptionDataSource.update(
            subscription = replaced.subscription.replacedAt(reading.readAt),
            readAt = maxOf(reading.readAt, replaced.readAt),
            recoverable = false,
            awaitsAcknowledgement = false,
        )
    }

    private suspend fun announceChange(owner: SubscriptionOwner) {
        val now = clock.now()
        val entitlement = entitlements.of(subscriptionDataSource.getAll(owner.userId), now)
        if (entitlement == owner.announced) return

        subscriptionOwnerDataSource.saveAnnounced(owner.userId, entitlement)
        eventProducer.send(BillingEvent.EntitlementChanged(owner.userId, entitlement, occurredAt = now))
    }
}
