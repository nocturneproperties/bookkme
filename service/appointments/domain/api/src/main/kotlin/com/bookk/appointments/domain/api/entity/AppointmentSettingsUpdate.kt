package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

@Serializable
data class AppointmentSettingsUpdate(
    @ProtoNumber(1) val businessId: Uuid,
    @ProtoNumber(2) val automaticApproval: Boolean,
    @ProtoNumber(3) val inBetweenBreakInMinutes: Int,
    @ProtoNumber(4) val appointmentNote: String,
    @ProtoNumber(5) val automaticCompletion: Boolean?,
    @ProtoNumber(6) val clientReminders: ClientReminders?,
    @ProtoNumber(7) val onlineBookingPaused: Boolean?,
    @ProtoNumber(8) val maxBookingDaysAhead: Int?,
    @ProtoNumber(9) val minBookingNoticeMinutes: Int?,
) {
    companion object {
        fun stub(
            businessId: Uuid = Uuid.random(),
            automaticApproval: Boolean = false,
            inBetweenBreakInMinutes: Int = 10,
            appointmentNote: String = "",
            automaticCompletion: Boolean? = null,
            clientReminders: ClientReminders? = null,
            onlineBookingPaused: Boolean? = null,
            maxBookingDaysAhead: Int? = null,
            minBookingNoticeMinutes: Int? = null,
        ): AppointmentSettingsUpdate {
            return AppointmentSettingsUpdate(
                businessId = businessId,
                automaticApproval = automaticApproval,
                inBetweenBreakInMinutes = inBetweenBreakInMinutes,
                appointmentNote = appointmentNote,
                automaticCompletion = automaticCompletion,
                clientReminders = clientReminders,
                onlineBookingPaused = onlineBookingPaused,
                maxBookingDaysAhead = maxBookingDaysAhead,
                minBookingNoticeMinutes = minBookingNoticeMinutes,
            )
        }
    }

    fun isMaxBookingDaysAheadValid(): Boolean {
        val limit = maxBookingDaysAhead ?: return true
        return limit in AppointmentSettings.MIN_BOOKING_DAYS_AHEAD..AppointmentSettings.MAX_BOOKING_DAYS_AHEAD
    }

    fun isMinBookingNoticeValid(): Boolean {
        val notice = minBookingNoticeMinutes ?: return true
        return notice in AppointmentSettings.NO_BOOKING_NOTICE_MINUTES..AppointmentSettings.MAX_BOOKING_NOTICE_MINUTES
    }

    fun keepsNoticeWithinBookingLimit(current: AppointmentSettings): Boolean {
        val notice = minBookingNoticeMinutes ?: current.minBookingNoticeMinutes
        val limit = maxBookingDaysAhead ?: current.maxBookingDaysAhead
        return notice.minutes <= limit.days
    }
}
