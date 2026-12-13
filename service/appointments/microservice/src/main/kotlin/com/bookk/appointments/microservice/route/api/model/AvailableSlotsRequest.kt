package com.bookk.appointments.microservice.route.api.model

import com.bookk.appointments.domain.api.entity.RequestedService
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
internal class AvailableSlotsRequest(
    @ProtoNumber(1) val businessId: Uuid,
    @ProtoNumber(2) val employeeId: Uuid,
    @ProtoNumber(3) val services: List<RequestedService>,
    @ProtoNumber(4) val from: LocalDate,
    @ProtoNumber(5) val to: LocalDate,
)
