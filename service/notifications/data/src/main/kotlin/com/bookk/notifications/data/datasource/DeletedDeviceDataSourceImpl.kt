package com.bookk.notifications.data.datasource

import com.bookk.core.data.DataSource
import com.bookk.core.data.forShare
import com.bookk.notifications.data.orm.table.DeletedDeviceTable
import com.bookk.notifications.domain.datasource.DeletedDeviceDataSource
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DeletedDeviceDataSourceImpl : DataSource(), DeletedDeviceDataSource {

    override suspend fun markDeleted(authId: Uuid, deviceUuid: Uuid, deletedAt: Instant) = dbQuery<Unit> {
        DeletedDeviceTable.insertIgnore {
            it[this.authId] = authId
            it[this.deviceUuid] = deviceUuid
            it[this.deletedAt] = deletedAt
        }
        DeletedDeviceTable.update({ isDevice(authId, deviceUuid) and (DeletedDeviceTable.deletedAt less deletedAt) }) {
            it[this.deletedAt] = deletedAt
        }
    }

    override suspend fun isDeletedSinceForShare(authId: Uuid, deviceUuid: Uuid, since: Instant): Boolean = dbQuery {
        DeletedDeviceTable
            .select(DeletedDeviceTable.deviceUuid)
            .where { isDevice(authId, deviceUuid) and (DeletedDeviceTable.deletedAt greaterEq since) }
            .forShare()
            .any()
    }

    override suspend fun deleteMarkedBefore(cutoff: Instant) = dbQuery<Unit> {
        DeletedDeviceTable.deleteWhere { DeletedDeviceTable.deletedAt less cutoff }
    }

    private fun isDevice(authId: Uuid, deviceUuid: Uuid): Op<Boolean> {
        return (DeletedDeviceTable.authId eq authId) and (DeletedDeviceTable.deviceUuid eq deviceUuid)
    }
}
