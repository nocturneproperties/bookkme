package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
enum class SubscriptionStatus {
    @ProtoNumber(0)
    ACTIVE,

    @ProtoNumber(1)
    GRACE,

    @ProtoNumber(2)
    EXPIRED,
}
