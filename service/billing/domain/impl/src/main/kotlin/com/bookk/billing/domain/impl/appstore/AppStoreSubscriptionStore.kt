package com.bookk.billing.domain.impl.appstore

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.StoreReadError
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.SubscriptionStore
import com.bookk.billing.domain.impl.tier.SubscriptionProduct
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.domain.entity.runSuspendCatching

internal class AppStoreSubscriptionStore(
    private val appStoreServers: AppStoreServers,
    private val subscriptionTiers: SubscriptionTiers,
) : SubscriptionStore {

    override val source: SubscriptionSource = SubscriptionSource.APP_STORE

    override suspend fun read(sourceId: SourceSubscriptionId): Result<StoreSubscription?> = runSuspendCatching {
        val id = AppStoreSubscriptionId.of(sourceId)
        appStoreServers
            .of(id.environment)
            .findSubscription(id.originalTransactionId)
            ?.let { it.toStoreSubscription(getProduct(it.productId)) }
    }

    override suspend fun acknowledge(
        sourceId: SourceSubscriptionId,
        subscription: StoreSubscription,
    ): Result<Unit> {
        return Result.success(Unit)
    }

    private fun getProduct(productId: String): SubscriptionProduct {
        return subscriptionTiers.findAppStoreProduct(productId) ?: throw StoreReadError.ProductUnknown()
    }
}
