package com.bookk.billing.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
internal class GooglePlayPurchaseRequest(
    @ProtoNumber(1) val purchaseToken: String,
)
