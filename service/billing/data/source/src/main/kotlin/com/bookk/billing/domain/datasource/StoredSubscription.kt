package com.bookk.billing.domain.datasource

import com.bookk.billing.domain.api.entity.Subscription
import kotlin.time.Instant
import kotlin.uuid.Uuid

data class StoredSubscription(
    val userId: Uuid,
    val subscription: Subscription,
    val readAt: Instant,
)
