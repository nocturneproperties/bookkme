package com.bookk.appointments.data.orm.table

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.date

object SentDaySummaryTable : Table("employee_day_summary_sent") {
    val employeeUserId = uuid("employee_user_id")
    val businessId = reference("business_id", AppointmentBusinessTable.id, onDelete = ReferenceOption.CASCADE).index()
    val day = date("day").index()

    override val primaryKey = PrimaryKey(employeeUserId, businessId, day)
}
