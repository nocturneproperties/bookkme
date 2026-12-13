package com.bookk.notifications.data.orm.table

import com.bookk.core.data.database.BaseUUIDTable

object NotificationSettingsTable : BaseUUIDTable("notification_settings") {
    val userId = uuid("user_id").uniqueIndex()
    val personalAppointments = bool("personal_appointments_enabled").default(true)
    val personalReminders = bool("personal_reminders_enabled").default(true)
    val businessAppointments = bool("business_appointments_enabled").default(true)
    val businessReminders = bool("business_reminders_enabled").default(false)
    val businessSchedule = bool("business_schedule_enabled").default(false)
}
