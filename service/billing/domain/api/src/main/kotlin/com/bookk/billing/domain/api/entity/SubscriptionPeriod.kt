package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
enum class SubscriptionPeriod {
    @ProtoNumber(0)
    MONTHLY,

    @ProtoNumber(1)
    YEARLY,
}
