package com.bookk.appointments.data.orm.entity

import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.core.data.DecoratorUuidEntityClass
import library.schedule.ExtraWorkDay
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.dao.UuidEntity
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import kotlin.uuid.Uuid

internal class ExtraWorkDayEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    var business by AppointmentBusinessEntity referencedOn ExtraWorkDaysTable.businessId
    var date by ExtraWorkDaysTable.date
    var startTime by ExtraWorkDaysTable.startTime
    var endTime by ExtraWorkDaysTable.endTime

    fun workHour(): WorkHour {
        return WorkHour(from = startTime, to = endTime)
    }

    companion object : DecoratorUuidEntityClass<ExtraWorkDayEntity>(ExtraWorkDaysTable) {
        fun batchReplace(businessId: Uuid, days: List<ExtraWorkDay>) {
            ExtraWorkDaysTable.deleteWhere { ExtraWorkDaysTable.businessId eq businessId }
            val rows = days.flatMap { day -> day.workingTime.map { day.date to it } }
            ExtraWorkDaysTable.batchInsert(rows) { (date, workHour) ->
                this[ExtraWorkDaysTable.businessId] = businessId
                this[ExtraWorkDaysTable.date] = date
                this[ExtraWorkDaysTable.startTime] = workHour.from
                this[ExtraWorkDaysTable.endTime] = workHour.to
            }
        }
    }
}

internal fun Iterable<ExtraWorkDayEntity>.toExtraWorkDays(): List<ExtraWorkDay> {
    return groupBy({ it.date }, { it.workHour() }).map { (date, hours) -> ExtraWorkDay(date, hours) }
}
