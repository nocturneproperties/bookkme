package com.bookk.appointments.domain.api.entity

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class AnalyticsDay(
    @ProtoNumber(1) val day: LocalDate,
    @ProtoNumber(2) val employeeId: Uuid,
    @ProtoNumber(3) val completed: Int,
    @ProtoNumber(4) val cancelled: Int,
    @ProtoNumber(5) val noShow: Int,
    @ProtoNumber(6) val unresolved: Int,
    @ProtoNumber(7) val scheduled: Int,
    @ProtoNumber(8) val earned: Long,
    @ProtoNumber(9) val lost: Long,
    @ProtoNumber(10) val scheduledValue: Long,
    @ProtoNumber(11) val upsellValue: Long,
    @ProtoNumber(12) val upsellVisits: Int,
    @ProtoNumber(13) val bookedMinutes: Long,
    @ProtoNumber(14) val fromNow: AnalyticsFromNow?,
    @ProtoNumber(15) val onlineCount: Int,
    @ProtoNumber(16) val lastMinuteCancellations: Int,
    @ProtoNumber(17) val leadTimeDays: List<AnalyticsBucket>,
    @ProtoNumber(18) val completedByHour: List<AnalyticsBucket>,
    @ProtoNumber(19) val services: List<AnalyticsServiceTotal>,
    @ProtoNumber(20) val requests: AnalyticsRequestTotals?,
) {
    companion object {
        fun stub(
            day: LocalDate = LocalDate(1970, 1, 1),
            employeeId: Uuid = Uuid.random(),
            completed: Int = 0,
            earned: Long = 0,
            fromNow: AnalyticsFromNow? = null,
            requests: AnalyticsRequestTotals? = null,
        ): AnalyticsDay {
            return AnalyticsDay(
                day = day,
                employeeId = employeeId,
                completed = completed,
                cancelled = 0,
                noShow = 0,
                unresolved = 0,
                scheduled = 0,
                earned = earned,
                lost = 0,
                scheduledValue = 0,
                upsellValue = 0,
                upsellVisits = 0,
                bookedMinutes = 0,
                fromNow = fromNow,
                onlineCount = 0,
                lastMinuteCancellations = 0,
                leadTimeDays = emptyList(),
                completedByHour = emptyList(),
                services = emptyList(),
                requests = requests,
            )
        }
    }
}
