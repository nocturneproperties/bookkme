package com.bookk.billing.domain.impl.store

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.StoreReadError
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.SubscriptionStore
import org.slf4j.LoggerFactory
import kotlin.time.Clock

private val subscriptionStoresLogger = LoggerFactory.getLogger(SubscriptionStores::class.java)

internal class SubscriptionStores(
    stores: List<SubscriptionStore>,
    private val clock: Clock,
) {
    private val bySource: Map<SubscriptionSource, SubscriptionStore> = stores.associateBy { it.source }

    suspend fun read(source: SubscriptionSource, sourceId: SourceSubscriptionId): StoreReading {
        val store = bySource[source] ?: return StoreReading.Unavailable

        val readAt = clock.now()
        val state = store.read(sourceId).getOrElse { return refusalOf(source, it) }
        return if (state == null) {
            StoreReading.Unknown
        } else {
            StoreReading.Found(state, readAt)
        }
    }

    suspend fun acknowledge(
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
        subscription: StoreSubscription,
    ): Result<Unit> {
        return bySource.getValue(source).acknowledge(sourceId, subscription)
    }

    private fun refusalOf(source: SubscriptionSource, cause: Throwable): StoreReading {
        return when (cause) {
            is StoreReadError.PurchasePending -> StoreReading.Pending
            is StoreReadError.ProductUnknown -> StoreReading.ProductUnknown
            else -> unavailable(source, cause)
        }
    }

    private fun unavailable(source: SubscriptionSource, cause: Throwable): StoreReading {
        subscriptionStoresLogger.warn("$source could not be read: ${cause::class.simpleName}")
        return StoreReading.Unavailable
    }
}
