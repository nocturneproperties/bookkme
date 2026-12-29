package com.bookk.appointments.domain.datasource

import library.permissions.ResourcePermission
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface AppointmentPermissionDataSource {
    suspend fun setPermission(
        userId: Uuid,
        businessId: Uuid,
        permission: ResourcePermission,
        suspended: Boolean,
        updatedAt: Instant?,
    )
    suspend fun getPermission(userId: Uuid, businessId: Uuid): ResourcePermission
    suspend fun isMember(userId: Uuid, businessId: Uuid): Boolean
    suspend fun getUserIdsAllowedToUpdate(businessIds: Collection<Uuid>): Map<Uuid, Set<Uuid>>
    suspend fun deleteForUser(userId: Uuid)
}
