package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
enum class SubscriptionSource {
    @ProtoNumber(0)
    APP_STORE,

    @ProtoNumber(1)
    GOOGLE_PLAY,
}
