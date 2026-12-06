package com.bookk.appointments.data.orm.table

import com.bookk.appointments.domain.api.entity.ReminderKind
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.timestamp

object SentReminderTable : Table("appointment_reminder_sent") {
    val appointmentId = reference("appointment_id", AppointmentTable.id, onDelete = ReferenceOption.CASCADE)
    val kind = enumerationByName("kind", 32, ReminderKind::class)
    val startsAt = timestamp("starts_at").index()

    override val primaryKey = PrimaryKey(appointmentId, kind, startsAt)
}
