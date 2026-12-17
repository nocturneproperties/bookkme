package com.bookk.business.data.orm.table

import com.bookk.core.data.database.BaseUUIDTable
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.datetime.date
import org.jetbrains.exposed.v1.datetime.time

object EmployeeExtraWorkDayTable : BaseUUIDTable("employee_extra_work_day") {
    val employeeId = reference("employee_id", EmployeeTable, onDelete = ReferenceOption.CASCADE)
    val date = date("date")
    val startTime = time("start_time")
    val endTime = time("end_time")

    init {
        index(false, employeeId, date)
    }
}
