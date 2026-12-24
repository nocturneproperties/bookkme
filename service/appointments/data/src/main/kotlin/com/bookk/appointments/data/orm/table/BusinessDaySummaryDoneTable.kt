package com.bookk.appointments.data.orm.table

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.date
import org.jetbrains.exposed.v1.datetime.timestamp

object BusinessDaySummaryDoneTable : Table("business_day_summary_done") {
    val businessId = reference("business_id", AppointmentBusinessTable.id, onDelete = ReferenceOption.CASCADE)
    val day = date("day").index()
    val dayStartsAt = timestamp("day_starts_at")

    override val primaryKey = PrimaryKey(businessId, day)
}
