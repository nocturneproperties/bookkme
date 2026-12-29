package com.bookk.core.data.eventstreaming.impl

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class UndatedTestEvent(
    @ProtoNumber(1) val userId: Uuid,
    @ProtoNumber(2) val name: String,
    @ProtoNumber(3) val topic: String,
    @ProtoNumber(4) val idempotencyKey: String = Uuid.random().toString(),
)
