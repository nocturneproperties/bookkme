package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.api.operation.RecordAppStorePurchase
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.domain.impl.appstore.AppStoreServers
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.domain.entity.runSuspendCatching
import kotlin.uuid.Uuid

internal class RecordAppStorePurchaseImpl(
    private val appStoreServers: AppStoreServers?,
    private val subscriptionTiers: SubscriptionTiers,
    private val recordPurchase: RecordPurchase,
    private val getSubscription: GetSubscription,
) : RecordAppStorePurchase {

    override suspend fun invoke(
        userId: Uuid,
        isDemo: Boolean,
        signedTransaction: String,
    ): Result<SubscriptionOverview> = runSuspendCatching {
        val sourceId = getVerifiedSourceId(signedTransaction)

        recordPurchase(userId, isDemo, SubscriptionSource.APP_STORE, sourceId).getOrThrow()
        getSubscription(userId, isDemo).getOrThrow()
    }

    private fun getVerifiedSourceId(signedTransaction: String): SourceSubscriptionId {
        val servers = appStoreServers ?: throw RecordAppStorePurchase.Error.StoreUnavailable()
        val purchase = servers.verifyPurchase(signedTransaction) ?: throw RecordAppStorePurchase.Error.PurchaseInvalid()
        val product = subscriptionTiers.findAppStoreProduct(purchase.productId)
        if (product == null) throw RecordAppStorePurchase.Error.ProductUnknown()
        return purchase.id.toSourceId()
    }
}
