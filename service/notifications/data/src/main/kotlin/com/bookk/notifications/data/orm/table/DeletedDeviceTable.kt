package com.bookk.notifications.data.orm.table

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.timestamp

object DeletedDeviceTable : Table("deleted_device") {
    val authId = uuid("auth_id")
    val deviceUuid = uuid("device_uuid")
    val deletedAt = timestamp("deleted_at")

    override val primaryKey = PrimaryKey(authId, deviceUuid)
}
