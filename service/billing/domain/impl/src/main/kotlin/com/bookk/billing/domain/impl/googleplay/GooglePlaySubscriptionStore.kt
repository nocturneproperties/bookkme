package com.bookk.billing.domain.impl.googleplay

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.SubscriptionStore
import com.bookk.billing.domain.impl.tier.SubscriptionProduct
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.domain.entity.runSuspendCatching

internal class GooglePlaySubscriptionStore(
    private val googlePlayServer: GooglePlayServer,
    private val subscriptionTiers: SubscriptionTiers,
) : SubscriptionStore {

    override val source: SubscriptionSource = SubscriptionSource.GOOGLE_PLAY

    override suspend fun read(sourceId: SourceSubscriptionId): Result<StoreSubscription?> = runSuspendCatching {
        googlePlayServer
            .findSubscription(sourceId.value)
            ?.takeIf { it.isPaid }
            ?.let { it.toStoreSubscription(getProduct(it)) }
    }

    private fun getProduct(subscription: GooglePlaySubscription): SubscriptionProduct {
        val product = subscriptionTiers.findGooglePlayProduct(subscription.productId, subscription.basePlanId)
        return requireNotNull(product) { "Unknown Google Play product" }
    }
}
