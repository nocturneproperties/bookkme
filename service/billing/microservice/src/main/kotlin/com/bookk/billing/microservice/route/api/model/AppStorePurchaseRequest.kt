package com.bookk.billing.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
internal class AppStorePurchaseRequest(
    @ProtoNumber(1) val signedTransaction: String,
)
