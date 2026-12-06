package com.bookk.business.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
internal class ServiceEmployees(
    @ProtoNumber(1) val ids: List<Uuid> = emptyList(),
)
