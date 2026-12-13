package com.bookk.appointments.microservice.route.api.model

import com.bookk.appointments.domain.api.entity.PriceAdjustmentDraft
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
internal class CompleteAppointmentRequest(
    @ProtoNumber(1) val priceAdjustment: PriceAdjustmentDraft?,
)
