package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class ClientReminders(
    @ProtoNumber(1) val offsets: List<ReminderOffset>,
) {
    fun isValid(): Boolean {
        return offsets.size <= MAX_REMINDERS && offsets.distinct().size == offsets.size
    }

    companion object {
        const val MAX_REMINDERS = 2
        val DEFAULT = ClientReminders(listOf(ReminderOffset.ONE_DAY))

        fun stub(offsets: List<ReminderOffset> = listOf(ReminderOffset.ONE_DAY)): ClientReminders {
            return ClientReminders(offsets)
        }
    }
}
