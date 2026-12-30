package com.bookk.billing.domain.datasource

import com.bookk.billing.domain.api.entity.Subscription
import kotlin.uuid.Uuid

interface SubscriptionDataSource {
    suspend fun getAll(userId: Uuid): List<Subscription>
    suspend fun create(userId: Uuid, subscription: Subscription, sourceId: SourceSubscriptionId)
}
