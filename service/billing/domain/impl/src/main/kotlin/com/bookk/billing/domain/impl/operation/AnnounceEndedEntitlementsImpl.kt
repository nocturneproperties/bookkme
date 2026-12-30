package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.operation.AnnounceEndedEntitlements
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.server.billing.client.api.event.BillingEvent
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AnnounceEndedEntitlementsImpl(
    private val subscriptionDataSource: SubscriptionDataSource,
    private val subscriptionOwnerDataSource: SubscriptionOwnerDataSource,
    private val entitlements: Entitlements,
    private val eventProducer: StandardEventProducer,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : AnnounceEndedEntitlements {

    override suspend fun invoke(): Result<Unit> {
        return runSuspendCatching {
            do {
                val now = clock.now()
                val subscriptionsByOwner = getSubscriptionsOfEnded(now)
                val changed = subscriptionsByOwner.mapValues { entitlements.of(it.value, now) }
                announceChanges(changed, now)
            } while (subscriptionsByOwner.size == BATCH)
        }
    }

    private suspend fun getSubscriptionsOfEnded(now: Instant): Map<Uuid, List<Subscription>> {
        return transactionManager.transactionOrThrow(TransactionIsolation.READ_COMMITTED) {
            val userIds = subscriptionOwnerDataSource.getUserIdsWithEndedEntitlement(now, BATCH)
            val subscriptions = subscriptionDataSource.getAllOf(userIds)
            userIds.associateWith { subscriptions[it].orEmpty() }
        }
    }

    private suspend fun announceChanges(changed: Map<Uuid, Entitlement>, now: Instant) {
        if (changed.isEmpty()) return

        transactionManager.transactionOrThrow(TransactionIsolation.READ_COMMITTED) {
            changed
                .filter { (userId, entitlement) ->
                    subscriptionOwnerDataSource.replaceEndedEntitlement(userId, entitlement, now)
                }
                .forEach { (userId, entitlement) ->
                    eventProducer.send(BillingEvent.EntitlementChanged(userId, entitlement, occurredAt = now))
                }
        }
    }

    private companion object {
        const val BATCH = 100
    }
}
