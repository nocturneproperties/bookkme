package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class AnalyticsBucket(
    @ProtoNumber(1) val start: Int,
    @ProtoNumber(2) val count: Int,
) {
    companion object {
        fun stub(start: Int = 0, count: Int = 1): AnalyticsBucket {
            return AnalyticsBucket(start = start, count = count)
        }
    }
}
