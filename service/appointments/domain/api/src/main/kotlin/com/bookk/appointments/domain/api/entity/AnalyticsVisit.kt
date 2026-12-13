package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class AnalyticsVisit(
    @ProtoNumber(1) val dayDelta: Int,
    @ProtoNumber(2) val employee: Int,
    @ProtoNumber(3) val status: AppointmentStatus,
    @ProtoNumber(4) val finalPrice: Long,
    @ProtoNumber(5) val hasAccount: Boolean,
) {
    companion object {
        fun stub(
            dayDelta: Int = 0,
            employee: Int = 0,
            status: AppointmentStatus = AppointmentStatus.COMPLETED,
            finalPrice: Long = 1000,
            hasAccount: Boolean = false,
        ): AnalyticsVisit {
            return AnalyticsVisit(
                dayDelta = dayDelta,
                employee = employee,
                status = status,
                finalPrice = finalPrice,
                hasAccount = hasAccount,
            )
        }
    }
}
