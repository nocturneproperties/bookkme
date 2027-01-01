package com.bookk.billing.domain.impl.appstore

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.SubscriptionStore
import com.bookk.billing.domain.impl.tier.SubscriptionProduct
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.domain.entity.runSuspendCatching
import org.slf4j.Logger
import org.slf4j.LoggerFactory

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

    private fun getProduct(productId: String): SubscriptionProduct {
        val product = subscriptionTiers.findAppStoreProduct(productId)
        if (product == null) logger.error("No subscription tier is sold in the App Store as $productId")
        return requireNotNull(product) { "Unknown App Store product" }
    }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(AppStoreSubscriptionStore::class.java)
    }
}
