package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class AnalyticsServiceTotal(
    @ProtoNumber(1) val serviceId: Uuid,
    @ProtoNumber(2) val completed: Int,
    @ProtoNumber(3) val revenue: Long,
) {
    companion object {
        fun stub(serviceId: Uuid = Uuid.random(), completed: Int = 1, revenue: Long = 0): AnalyticsServiceTotal {
            return AnalyticsServiceTotal(serviceId = serviceId, completed = completed, revenue = revenue)
        }
    }
}
