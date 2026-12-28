package com.bookk.appointments.data.orm.table

import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.core.data.database.BaseUUIDTable
import org.jetbrains.exposed.v1.core.ReferenceOption

object SettingsTable : BaseUUIDTable("appointment_settings") {
    val businessId = reference(
        "business_id",
        AppointmentBusinessTable,
        onDelete = ReferenceOption.CASCADE,
    ).uniqueIndex()
    val inBetweenBreakInMinutes = integer("in_between_break_in_minutes")
    val appointmentNote = varchar("appointment_note", 2048)
    val automaticApproval = bool("automatic_approval")
    val automaticCompletion = bool("automatic_completion").default(true)
    val maxPendingRequestsPerClient = integer("max_pending_requests_per_client").nullable()
    val clientReminders = byte("client_reminders").default(ReminderOffsetBits.ONE_DAY)
    val onlineBookingPaused = bool("online_booking_paused").default(false)
    val maxBookingDaysAhead = integer("max_booking_days_ahead").default(AppointmentSettings.MAX_BOOKING_DAYS_AHEAD)
    val minBookingNoticeMinutes = integer("min_booking_notice_minutes")
        .default(AppointmentSettings.NO_BOOKING_NOTICE_MINUTES)
}
