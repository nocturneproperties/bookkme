package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class AnalyticsRequestTotals(
    @ProtoNumber(1) val created: Int,
    @ProtoNumber(6) val expired: Int,
) {
    companion object {
        fun stub(created: Int = 0, expired: Int = 0): AnalyticsRequestTotals {
            return AnalyticsRequestTotals(created = created, expired = expired)
        }
    }
}
