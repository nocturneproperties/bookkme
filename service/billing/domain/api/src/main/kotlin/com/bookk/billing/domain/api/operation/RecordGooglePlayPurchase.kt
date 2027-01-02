package com.bookk.billing.domain.api.operation

import com.bookk.billing.domain.api.entity.SubscriptionOverview
import kotlin.uuid.Uuid

interface RecordGooglePlayPurchase {
    suspend operator fun invoke(userId: Uuid, isDemo: Boolean, purchaseToken: String): Result<SubscriptionOverview>
}
