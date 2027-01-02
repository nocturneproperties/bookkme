package com.bookk.billing.domain.impl.recording

import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.StoredSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import kotlin.uuid.Uuid

internal class SubscriptionBuyers(
    private val subscriptionDataSource: SubscriptionDataSource,
    private val subscriptionOwnerDataSource: SubscriptionOwnerDataSource,
) {
    suspend fun findUserId(
        source: SubscriptionSource,
        state: StoreSubscription,
        stored: StoredSubscription?,
    ): Uuid? {
        return stored?.userId
            ?: state.purchaseAccountId?.let { subscriptionOwnerDataSource.findUserId(it) }
            ?: state.replacedSourceId?.let { subscriptionDataSource.find(source, it)?.userId }
    }
}
