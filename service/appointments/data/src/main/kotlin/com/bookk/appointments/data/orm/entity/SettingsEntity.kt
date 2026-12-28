package com.bookk.appointments.data.orm.entity

import com.bookk.appointments.data.orm.table.ReminderOffsetBits
import com.bookk.appointments.data.orm.table.SettingsTable
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentSettingsUpdate
import com.bookk.appointments.domain.api.entity.ClientReminders
import com.bookk.core.data.DecoratorUuidEntityClass
import kotlinx.datetime.TimeZone
import library.permissions.ResourcePermission
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.dao.UuidEntity
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class SettingsEntity(id: EntityID<Uuid>) : UuidEntity(id) {

    var business by AppointmentBusinessEntity referencedOn SettingsTable.businessId
    var automaticApproval by SettingsTable.automaticApproval
    var automaticCompletion by SettingsTable.automaticCompletion
    var inBetweenBreakInMinutes by SettingsTable.inBetweenBreakInMinutes
    var appointmentNote by SettingsTable.appointmentNote
    var updatedAt by SettingsTable.updatedAt
    val maxPendingRequestsPerClient by SettingsTable.maxPendingRequestsPerClient
    var clientReminders by SettingsTable.clientReminders
    var onlineBookingPaused by SettingsTable.onlineBookingPaused
    var maxBookingDaysAhead by SettingsTable.maxBookingDaysAhead
    var minBookingNoticeMinutes by SettingsTable.minBookingNoticeMinutes

    fun domain(): AppointmentSettings {
        return AppointmentSettings(
            id = id.value,
            businessId = business.id.value,
            timeZone = TimeZone.of(business.timezone),
            schedule = business.schedule(),
            automaticApproval = automaticApproval,
            inBetweenBreakInMinutes = inBetweenBreakInMinutes,
            appointmentNote = appointmentNote,
            permissions = ResourcePermission.NONE,
            automaticCompletion = automaticCompletion,
            maxPendingRequestsPerClient = maxPendingRequestsPerClient
                ?: AppointmentSettings.DEFAULT_MAX_PENDING_REQUESTS_PER_CLIENT,
            clientReminders = ClientReminders(ReminderOffsetBits.offsets(clientReminders)),
            onlineBookingPaused = onlineBookingPaused,
            maxBookingDaysAhead = maxBookingDaysAhead,
            minBookingNoticeMinutes = minBookingNoticeMinutes,
        )
    }

    companion object : DecoratorUuidEntityClass<SettingsEntity>(SettingsTable) {
        fun new(settings: AppointmentSettings): SettingsEntity = new {
            business = AppointmentBusinessEntity[settings.businessId]
            inBetweenBreakInMinutes = settings.inBetweenBreakInMinutes
            appointmentNote = settings.appointmentNote
            automaticApproval = settings.automaticApproval
            automaticCompletion = settings.automaticCompletion
            clientReminders = ReminderOffsetBits.of(settings.clientReminders.offsets)
            onlineBookingPaused = settings.onlineBookingPaused
            maxBookingDaysAhead = settings.maxBookingDaysAhead
            minBookingNoticeMinutes = settings.minBookingNoticeMinutes
        }

        fun findByBusinessIdAndUpdate(update: AppointmentSettingsUpdate): SettingsEntity? = findSingleByAndUpdate(
            op = SettingsTable.businessId eq update.businessId,
        ) {
            it.inBetweenBreakInMinutes = update.inBetweenBreakInMinutes
            it.appointmentNote = update.appointmentNote
            it.automaticApproval = update.automaticApproval
            update.automaticCompletion?.let { automaticCompletion -> it.automaticCompletion = automaticCompletion }
            update.clientReminders?.let { reminders -> it.clientReminders = ReminderOffsetBits.of(reminders.offsets) }
            update.onlineBookingPaused?.let { paused -> it.onlineBookingPaused = paused }
            update.maxBookingDaysAhead?.let { days -> it.maxBookingDaysAhead = days }
            update.minBookingNoticeMinutes?.let { minutes -> it.minBookingNoticeMinutes = minutes }
            it.updatedAt = Clock.System.now()
        }
    }
}
