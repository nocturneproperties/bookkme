package com.bookk.notifications.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class PersonalNotifications(
    @ProtoNumber(1) val appointments: Boolean,
    @ProtoNumber(2) val reminders: Boolean,
) {
    companion object {
        val DEFAULT = PersonalNotifications(appointments = true, reminders = true)

        fun stub(appointments: Boolean = true, reminders: Boolean = true): PersonalNotifications {
            return PersonalNotifications(appointments, reminders)
        }
    }
}
