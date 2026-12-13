package com.bookk.business.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
internal class QuoteRequest(@ProtoNumber(1) val serviceIds: List<Uuid>)
