package com.bookk.notifications.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
internal class UpdateTokenRequest(@ProtoNumber(1) val token: String)
