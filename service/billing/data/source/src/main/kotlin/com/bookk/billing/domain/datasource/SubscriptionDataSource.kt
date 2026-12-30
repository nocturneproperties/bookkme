package com.bookk.billing.domain.datasource

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionSource
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface SubscriptionDataSource {
    suspend fun getAll(userId: Uuid): List<Subscription>
    suspend fun getAllOf(userIds: List<Uuid>): Map<Uuid, List<Subscription>>
    suspend fun find(source: SubscriptionSource, sourceId: SourceSubscriptionId): StoredSubscription?
    suspend fun getOverdueIds(since: Instant, now: Instant): List<Uuid>
    suspend fun findSourceReference(id: Uuid): SourceReference?
    suspend fun create(userId: Uuid, subscription: Subscription, sourceId: SourceSubscriptionId, readAt: Instant)
    suspend fun update(subscription: Subscription, readAt: Instant)
    suspend fun deleteAll(userId: Uuid)
}
