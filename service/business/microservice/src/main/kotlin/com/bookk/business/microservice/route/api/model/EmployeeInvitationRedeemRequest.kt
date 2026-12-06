package com.bookk.business.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
internal class EmployeeInvitationRedeemRequest(
    @ProtoNumber(1) val code: String,
)
