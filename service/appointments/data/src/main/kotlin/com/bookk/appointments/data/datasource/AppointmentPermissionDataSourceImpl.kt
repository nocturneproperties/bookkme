package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentPermissionGrantsTable
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.core.data.DataSource
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.upsert
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentPermissionDataSourceImpl : DataSource(), AppointmentPermissionDataSource {

    override suspend fun setPermission(
        userId: Uuid,
        businessId: Uuid,
        permission: ResourcePermission,
        suspended: Boolean,
        updatedAt: Instant?,
    ) {
        dbQuery {
            if (isOutdated(userId, businessId, updatedAt)) return@dbQuery

            AppointmentPermissionGrantsTable.upsert {
                it[this.userId] = userId
                it[this.businessId] = businessId
                it[this.canView] = permission.view
                it[this.canUpdate] = permission.update
                it[this.canDelete] = permission.delete
                it[this.suspended] = suspended
                it[this.sourceUpdatedAt] = updatedAt
            }
        }
    }

    private fun isOutdated(userId: Uuid, businessId: Uuid, updatedAt: Instant?): Boolean {
        val storedUpdatedAt = AppointmentPermissionGrantsTable
            .select(AppointmentPermissionGrantsTable.sourceUpdatedAt)
            .where {
                (AppointmentPermissionGrantsTable.userId eq userId) and
                    (AppointmentPermissionGrantsTable.businessId eq businessId)
            }
            .forUpdate()
            .singleOrNull()
            ?.get(AppointmentPermissionGrantsTable.sourceUpdatedAt)
            ?: return false
        return updatedAt == null || updatedAt < storedUpdatedAt
    }

    override suspend fun getPermission(userId: Uuid, businessId: Uuid): ResourcePermission {
        val grant = dbQuery {
            AppointmentPermissionGrantsTable
                .select(
                    AppointmentPermissionGrantsTable.canView,
                    AppointmentPermissionGrantsTable.canUpdate,
                    AppointmentPermissionGrantsTable.canDelete,
                    AppointmentPermissionGrantsTable.suspended,
                )
                .where {
                    (AppointmentPermissionGrantsTable.userId eq userId) and
                        (AppointmentPermissionGrantsTable.businessId eq businessId)
                }
                .singleOrNull()
        } ?: return ResourcePermission.NONE
        if (grant[AppointmentPermissionGrantsTable.suspended]) throw EmployeeAccessSuspended()
        return ResourcePermission(
            view = grant[AppointmentPermissionGrantsTable.canView],
            update = grant[AppointmentPermissionGrantsTable.canUpdate],
            delete = grant[AppointmentPermissionGrantsTable.canDelete],
        )
    }

    override suspend fun isMember(userId: Uuid, businessId: Uuid): Boolean {
        val suspended = dbQuery {
            AppointmentPermissionGrantsTable
                .select(AppointmentPermissionGrantsTable.suspended)
                .where {
                    (AppointmentPermissionGrantsTable.userId eq userId) and
                        (AppointmentPermissionGrantsTable.businessId eq businessId)
                }
                .singleOrNull()
                ?.get(AppointmentPermissionGrantsTable.suspended)
        } ?: return false
        if (suspended) throw EmployeeAccessSuspended()
        return true
    }

    override suspend fun getUserIdsAllowedToUpdate(businessIds: Collection<Uuid>): Map<Uuid, Set<Uuid>> {
        if (businessIds.isEmpty()) return emptyMap()
        return dbQuery {
            AppointmentPermissionGrantsTable
                .select(AppointmentPermissionGrantsTable.businessId, AppointmentPermissionGrantsTable.userId)
                .where {
                    (AppointmentPermissionGrantsTable.businessId inList businessIds) and
                        (AppointmentPermissionGrantsTable.canUpdate eq true) and
                        (AppointmentPermissionGrantsTable.suspended eq false)
                }
                .groupBy(
                    { it[AppointmentPermissionGrantsTable.businessId].value },
                    { it[AppointmentPermissionGrantsTable.userId] },
                )
                .mapValues { (_, userIds) -> userIds.toSet() }
        }
    }

    override suspend fun deleteForUser(userId: Uuid) = dbQuery<Unit> {
        AppointmentPermissionGrantsTable.deleteWhere { AppointmentPermissionGrantsTable.userId eq userId }
    }
}
