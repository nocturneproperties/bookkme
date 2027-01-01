package com.bookk.billing.domain.impl.store

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.SubscriptionStore
import org.slf4j.LoggerFactory
import kotlin.time.Clock

private val subscriptionStoresLogger = LoggerFactory.getLogger(SubscriptionStores::class.java)

internal class SubscriptionStores(stores: List<SubscriptionStore>, private val clock: Clock) {
    private val bySource: Map<SubscriptionSource, SubscriptionStore> = stores.associateBy { it.source }

    suspend fun read(source: SubscriptionSource, sourceId: SourceSubscriptionId): StoreReading {
        val store = bySource[source] ?: return StoreReading.Unavailable

        val readAt = clock.now()
        return store.read(sourceId).fold(
            onSuccess = { state -> state?.let { StoreReading.Found(it, readAt) } ?: StoreReading.Unknown },
            onFailure = { unavailable(source, it) },
        )
    }

    private fun unavailable(source: SubscriptionSource, cause: Throwable): StoreReading {
        subscriptionStoresLogger.warn("$source could not be read: ${cause::class.simpleName}")
        return StoreReading.Unavailable
    }
}
