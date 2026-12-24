package com.bookk.auth.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
internal class AccountRecoveryStartRequest(
    @ProtoNumber(1) val email: String,
)
