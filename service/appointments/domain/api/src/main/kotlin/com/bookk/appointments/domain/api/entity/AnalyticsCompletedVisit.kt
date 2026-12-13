package com.bookk.appointments.domain.api.entity

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class AnalyticsCompletedVisit(
    val employeeId: Uuid,
    val start: Instant,
    val booked: List<AnalyticsServiceLine>,
    val adjusted: List<AnalyticsServiceLine>,
) {
    val finalServices: List<AnalyticsServiceLine> get() = adjusted.ifEmpty { booked }

    companion object {
        fun stub(
            employeeId: Uuid = Uuid.random(),
            start: Instant = Instant.fromEpochMilliseconds(0),
            booked: List<AnalyticsServiceLine> = listOf(AnalyticsServiceLine.stub()),
            adjusted: List<AnalyticsServiceLine> = emptyList(),
        ): AnalyticsCompletedVisit {
            return AnalyticsCompletedVisit(employeeId = employeeId, start = start, booked = booked, adjusted = adjusted)
        }
    }
}
