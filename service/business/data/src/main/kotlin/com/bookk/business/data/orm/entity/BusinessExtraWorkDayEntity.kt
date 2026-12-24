package com.bookk.business.data.orm.entity

import com.bookk.business.data.orm.table.BusinessExtraWorkDayTable
import com.bookk.core.data.DecoratorUuidEntityClass
import library.schedule.ExtraWorkDay
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.dao.UuidEntity
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import kotlin.uuid.Uuid

internal class BusinessExtraWorkDayEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    var business by BusinessEntity referencedOn BusinessExtraWorkDayTable.businessId
    var date by BusinessExtraWorkDayTable.date
    var startTime by BusinessExtraWorkDayTable.startTime
    var endTime by BusinessExtraWorkDayTable.endTime

    fun workHour(): WorkHour {
        return WorkHour(from = startTime, to = endTime)
    }

    companion object : DecoratorUuidEntityClass<BusinessExtraWorkDayEntity>(BusinessExtraWorkDayTable) {
        fun batchReplace(businessId: Uuid, days: List<ExtraWorkDay>) {
            BusinessExtraWorkDayTable.deleteWhere { BusinessExtraWorkDayTable.businessId eq businessId }
            val rows = days.flatMap { day -> day.workingTime.map { day.date to it } }
            BusinessExtraWorkDayTable.batchInsert(rows) { (date, workHour) ->
                this[BusinessExtraWorkDayTable.businessId] = businessId
                this[BusinessExtraWorkDayTable.date] = date
                this[BusinessExtraWorkDayTable.startTime] = workHour.from
                this[BusinessExtraWorkDayTable.endTime] = workHour.to
            }
        }
    }
}

internal fun Iterable<BusinessExtraWorkDayEntity>.toExtraWorkDays(): List<ExtraWorkDay> {
    return groupBy({ it.date }, { it.workHour() }).map { (date, hours) -> ExtraWorkDay(date, hours) }
}
