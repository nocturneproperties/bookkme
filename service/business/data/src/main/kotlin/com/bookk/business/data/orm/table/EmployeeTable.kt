package com.bookk.business.data.orm.table

import com.bookk.business.domain.api.employee.entity.ScheduleFollowing
import com.bookk.core.data.database.BaseUUIDTable
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.datetime.timestamp

object EmployeeTable : BaseUUIDTable("employee") {
    val businessId = reference("business_id", BusinessTable, onDelete = ReferenceOption.CASCADE).index()
    val userId = uuid("user_id").index()
    val nameEncrypted = binary("name_encrypted", 2080)
    val lastNameEncrypted = binary("lastname_encrypted", 2080)
    val phoneEncrypted = binary("phone_encrypted", 2080).nullable()
    val emailEncrypted = binary("email_encrypted", 2080).nullable()
    val sourceUpdatedAt = timestamp("source_updated_at").nullable()
    val workingDays = byte("working_days").default(0)
    val suspendedAt = timestamp("suspended_at").nullable()
    val labelEncrypted = binary("label_encrypted", 429).nullable()
    val leavesAt = timestamp("leaves_at").nullable()
    val scheduleFollowing = enumerationByName("schedule_following", 16, ScheduleFollowing::class)
        .default(ScheduleFollowing.OWN)

    init {
        uniqueIndex(businessId, userId)
    }
}
