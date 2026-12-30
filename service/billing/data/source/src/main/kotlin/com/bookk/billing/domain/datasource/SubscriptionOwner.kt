package com.bookk.billing.domain.datasource

import com.bookk.billing.domain.api.entity.Entitlement
import kotlin.uuid.Uuid

data class SubscriptionOwner(
    val userId: Uuid,
    val purchaseAccountId: Uuid,
    val announced: Entitlement,
) {
    companion object {
        fun stub(
            userId: Uuid = Uuid.random(),
            purchaseAccountId: Uuid = Uuid.random(),
            announced: Entitlement = Entitlement.NONE,
        ): SubscriptionOwner {
            return SubscriptionOwner(userId, purchaseAccountId, announced)
        }
    }
}
