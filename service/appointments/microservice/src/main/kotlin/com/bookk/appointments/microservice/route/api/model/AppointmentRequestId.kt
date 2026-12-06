package com.bookk.appointments.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
internal class AppointmentRequestId(
    @ProtoNumber(1) val requestId: Uuid,
)
