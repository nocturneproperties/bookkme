package com.bookk.billing.domain.impl.googleplay

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.StoreReadError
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
            ?.takeUnless { it.isPaymentCancelled }
            ?.also { if (it.isPaymentPending) throw StoreReadError.PurchasePending() }
            ?.let { it.toStoreSubscription(getProduct(it)) }
    }

    override suspend fun acknowledge(
        sourceId: SourceSubscriptionId,
        subscription: StoreSubscription,
    ): Result<Unit> = runSuspendCatching {
        val tier = subscriptionTiers.getByIdOrLargestIfUnknown(subscription.tierId)
        googlePlayServer.acknowledge(tier.googlePlay.productId, sourceId.value)
    }

    private fun getProduct(subscription: GooglePlaySubscription): SubscriptionProduct {
        return subscriptionTiers.findGooglePlayProduct(
            subscription.productId,
            subscription.basePlanId,
        ) ?: throw StoreReadError.ProductUnknown()
    }
}
