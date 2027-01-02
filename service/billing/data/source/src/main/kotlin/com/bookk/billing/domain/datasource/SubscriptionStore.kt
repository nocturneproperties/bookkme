package com.bookk.billing.domain.datasource

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource

interface SubscriptionStore {
    val source: SubscriptionSource

    suspend fun read(sourceId: SourceSubscriptionId): Result<StoreSubscription?>
    suspend fun acknowledge(sourceId: SourceSubscriptionId, subscription: StoreSubscription): Result<Unit>
}
