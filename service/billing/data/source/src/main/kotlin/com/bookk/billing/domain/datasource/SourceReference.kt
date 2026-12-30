package com.bookk.billing.domain.datasource

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource

data class SourceReference(
    val source: SubscriptionSource,
    val sourceId: SourceSubscriptionId,
)
