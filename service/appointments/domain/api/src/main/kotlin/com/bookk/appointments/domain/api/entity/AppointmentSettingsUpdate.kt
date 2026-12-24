package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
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
            )
        }
    }

    fun isMaxBookingDaysAheadValid(): Boolean {
        val limit = maxBookingDaysAhead ?: return true
        return limit in AppointmentSettings.MIN_BOOKING_DAYS_AHEAD..AppointmentSettings.MAX_BOOKING_DAYS_AHEAD
    }
}
