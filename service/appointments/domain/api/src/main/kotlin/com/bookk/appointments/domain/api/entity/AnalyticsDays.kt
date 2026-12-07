package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class AnalyticsDays(
    @ProtoNumber(1) val currency: String,
    @ProtoNumber(2) val scale: Int,
    @ProtoNumber(3) val days: List<AnalyticsDay>,
) {
    companion object {
        fun stub(
            currency: String = "USD",
            scale: Int = 2,
            days: List<AnalyticsDay> = emptyList(),
        ): AnalyticsDays {
            return AnalyticsDays(currency = currency, scale = scale, days = days)
        }
    }
}
