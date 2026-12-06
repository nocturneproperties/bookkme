package com.bookk.notifications.data.orm.entity

import com.bookk.core.data.DecoratorUuidEntityClass
import com.bookk.notifications.data.orm.table.NotificationChannelsTable
import com.bookk.notifications.data.orm.table.NotificationSettingsTable
import com.bookk.notifications.domain.api.entity.BusinessNotifications
import com.bookk.notifications.domain.api.entity.NotificationChannelSettings
import com.bookk.notifications.domain.api.entity.NotificationSettings
import com.bookk.notifications.domain.api.entity.PersonalNotifications
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.dao.UuidEntity
import kotlin.uuid.Uuid

internal class NotificationSettingsEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    var userId by NotificationSettingsTable.userId
    var personalAppointments by NotificationSettingsTable.personalAppointments
    var personalReminders by NotificationSettingsTable.personalReminders
    var businessAppointments by NotificationSettingsTable.businessAppointments
    var businessReminders by NotificationSettingsTable.businessReminders
    var businessSchedule by NotificationSettingsTable.businessSchedule
    val channels by NotificationChannelsEntity referrersOn NotificationChannelsTable.settingsId

    fun domain(): NotificationSettings {
        return NotificationSettings(
            id = id.value,
            userId = userId,
            channels = channels.map {
                NotificationChannelSettings(
                    id = it.id.value,
                    channel = it.channel,
                    enabled = it.enabled,
                    availableToClients = it.availableToClients,
                )
            },
            personal = PersonalNotifications(appointments = personalAppointments, reminders = personalReminders),
            business = BusinessNotifications(
                appointments = businessAppointments,
                reminders = businessReminders,
                schedule = businessSchedule,
            ),
        )
    }

    companion object : DecoratorUuidEntityClass<NotificationSettingsEntity>(NotificationSettingsTable)
}
