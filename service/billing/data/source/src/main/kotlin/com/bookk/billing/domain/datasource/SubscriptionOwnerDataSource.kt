package com.bookk.billing.domain.datasource

import com.bookk.billing.domain.api.entity.Entitlement
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface SubscriptionOwnerDataSource {
    suspend fun getOrCreatePurchaseAccountId(userId: Uuid): Uuid
    suspend fun getOrCreateForUpdate(userId: Uuid): SubscriptionOwner
    suspend fun getForUpdate(userId: Uuid): SubscriptionOwner?
    suspend fun findPurchaseAccountId(userId: Uuid): Uuid?
    suspend fun findUserId(purchaseAccountId: Uuid): Uuid?
    suspend fun getUserIdsWithEndedEntitlement(now: Instant, limit: Int): List<Uuid>
    suspend fun saveAnnounced(userId: Uuid, entitlement: Entitlement)
    suspend fun replaceEndedEntitlement(userId: Uuid, entitlement: Entitlement, now: Instant): Boolean
    suspend fun delete(userId: Uuid)
}
