package com.bookk.billing.domain.datasource

import kotlin.uuid.Uuid

interface SubscriptionOwnerDataSource {
    suspend fun getOrCreatePurchaseAccountId(userId: Uuid): Uuid
}
