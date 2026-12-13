package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class AnalyticsFromNow(
    @ProtoNumber(1) val bookedMinutes: Long,
    @ProtoNumber(2) val scheduledValue: Long,
    @ProtoNumber(3) val scheduled: Int,
) {
    companion object {
        fun stub(bookedMinutes: Long = 0, scheduledValue: Long = 0, scheduled: Int = 0): AnalyticsFromNow {
            return AnalyticsFromNow(
                bookedMinutes = bookedMinutes,
                scheduledValue = scheduledValue,
                scheduled = scheduled,
            )
        }
    }
}
