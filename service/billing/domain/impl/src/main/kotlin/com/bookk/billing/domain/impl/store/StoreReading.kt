package com.bookk.billing.domain.impl.store

import com.bookk.billing.domain.datasource.StoreSubscription
import kotlin.time.Instant

internal sealed interface StoreReading {
    data class Found(val state: StoreSubscription, val readAt: Instant) : StoreReading

    data object Unknown : StoreReading
    data object Pending : StoreReading
    data object ProductUnknown : StoreReading

    data object Unavailable : StoreReading
}
