package com.bookk.auth.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
internal class EmailConfirmation(
    @ProtoNumber(1) val verificationId: Uuid,
    @ProtoNumber(2) val code: String,
)
