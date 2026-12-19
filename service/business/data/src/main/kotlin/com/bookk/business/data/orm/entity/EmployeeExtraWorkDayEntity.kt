package com.bookk.business.data.orm.entity

import com.bookk.business.data.orm.table.EmployeeExtraWorkDayTable
import com.bookk.core.data.DecoratorUuidEntityClass
import library.schedule.ExtraWorkDay
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.dao.UuidEntity
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import kotlin.uuid.Uuid

internal class EmployeeExtraWorkDayEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    var employee by EmployeeEntity referencedOn EmployeeExtraWorkDayTable.employeeId
    var date by EmployeeExtraWorkDayTable.date
    var startTime by EmployeeExtraWorkDayTable.startTime
    var endTime by EmployeeExtraWorkDayTable.endTime

    fun workHour(): WorkHour {
        return WorkHour(from = startTime, to = endTime)
    }

    companion object : DecoratorUuidEntityClass<EmployeeExtraWorkDayEntity>(EmployeeExtraWorkDayTable) {
        fun batchReplace(employeeId: Uuid, days: List<ExtraWorkDay>) {
            batchReplace(listOf(employeeId), days)
        }

        fun batchReplace(employeeIds: List<Uuid>, days: List<ExtraWorkDay>) {
            EmployeeExtraWorkDayTable.deleteWhere { EmployeeExtraWorkDayTable.employeeId inList employeeIds }
            val dayHours = days.flatMap { day -> day.workingTime.map { day.date to it } }
            val rows = employeeIds.flatMap { employeeId ->
                dayHours.map { (date, workHour) -> Triple(employeeId, date, workHour) }
            }
            EmployeeExtraWorkDayTable.batchInsert(rows) { (employeeId, date, workHour) ->
                this[EmployeeExtraWorkDayTable.employeeId] = employeeId
                this[EmployeeExtraWorkDayTable.date] = date
                this[EmployeeExtraWorkDayTable.startTime] = workHour.from
                this[EmployeeExtraWorkDayTable.endTime] = workHour.to
            }
        }
    }
}

internal fun Iterable<EmployeeExtraWorkDayEntity>.toExtraWorkDays(): List<ExtraWorkDay> {
    return groupBy({ it.date }, { it.workHour() }).map { (date, hours) -> ExtraWorkDay(date, hours) }
}
