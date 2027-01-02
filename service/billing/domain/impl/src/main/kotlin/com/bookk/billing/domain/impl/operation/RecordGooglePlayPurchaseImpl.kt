package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.api.operation.RecordGooglePlayPurchase
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.core.domain.entity.runSuspendCatching
import kotlin.uuid.Uuid

internal class RecordGooglePlayPurchaseImpl(
    private val recordPurchase: RecordPurchase,
    private val getSubscription: GetSubscription,
) : RecordGooglePlayPurchase {

    override suspend fun invoke(
        userId: Uuid,
        isDemo: Boolean,
        purchaseToken: String,
    ): Result<SubscriptionOverview> = runSuspendCatching {
        val sourceId = SourceSubscriptionId(purchaseToken)
        recordPurchase(userId, isDemo, SubscriptionSource.GOOGLE_PLAY, sourceId).getOrThrow()
        getSubscription(userId, isDemo).getOrThrow()
    }
}
