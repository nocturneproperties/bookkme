package com.bookk.notifications.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class BusinessNotifications(
    @ProtoNumber(1) val appointments: Boolean,
    @ProtoNumber(2) val reminders: Boolean,
    @ProtoNumber(3) val schedule: Boolean,
) {
    companion object {
        val DEFAULT = BusinessNotifications(appointments = true, reminders = false, schedule = true)

        fun stub(
            appointments: Boolean = true,
            reminders: Boolean = false,
            schedule: Boolean = true,
        ): BusinessNotifications {
            return BusinessNotifications(appointments, reminders, schedule)
        }
    }
}
