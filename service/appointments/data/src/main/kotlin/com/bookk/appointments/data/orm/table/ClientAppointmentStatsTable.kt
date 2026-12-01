package com.bookk.appointments.data.orm.table

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

object ClientAppointmentStatsTable : Table("client_appointment_stats") {
    val businessId = reference("business_id", AppointmentBusinessTable.id, onDelete = ReferenceOption.CASCADE)
    val clientId = uuid("client_id")
    val appointmentCount = integer("appointment_count").default(0)
    val noShowCount = integer("no_show_count").default(0)

    override val primaryKey = PrimaryKey(businessId, clientId)

    init {
        index("client_appointment_stats_client_id", false, clientId)
    }
}
