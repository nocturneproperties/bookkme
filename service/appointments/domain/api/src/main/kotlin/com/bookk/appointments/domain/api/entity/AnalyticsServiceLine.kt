package com.bookk.appointments.domain.api.entity

import kotlin.uuid.Uuid

data class AnalyticsServiceLine(
    val serviceId: Uuid,
    val priceUnscaled: Long,
    val count: Int,
) {
    companion object {
        fun stub(serviceId: Uuid = Uuid.random(), priceUnscaled: Long = 1000, count: Int = 1): AnalyticsServiceLine {
            return AnalyticsServiceLine(serviceId = serviceId, priceUnscaled = priceUnscaled, count = count)
        }
    }
}
