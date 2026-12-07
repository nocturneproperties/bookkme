package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class AnalyticsRequestTotals(
    @ProtoNumber(1) val created: Int,
    @ProtoNumber(2) val pending: Int,
    @ProtoNumber(3) val answered: Int,
    @ProtoNumber(4) val answeredWithinHour: Int,
    @ProtoNumber(5) val responseMinutes: List<AnalyticsBucket>,
) {
    companion object {
        fun stub(
            created: Int = 0,
            pending: Int = 0,
            answered: Int = 0,
            answeredWithinHour: Int = 0,
            responseMinutes: List<AnalyticsBucket> = emptyList(),
        ): AnalyticsRequestTotals {
            return AnalyticsRequestTotals(
                created = created,
                pending = pending,
                answered = answered,
                answeredWithinHour = answeredWithinHour,
                responseMinutes = responseMinutes,
            )
        }
    }
}
