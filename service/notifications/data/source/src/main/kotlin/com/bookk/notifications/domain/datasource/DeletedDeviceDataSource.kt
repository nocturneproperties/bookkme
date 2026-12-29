package com.bookk.notifications.domain.datasource

import kotlin.time.Instant
import kotlin.uuid.Uuid

interface DeletedDeviceDataSource {
    suspend fun markDeleted(authId: Uuid, deviceUuid: Uuid, deletedAt: Instant)
    suspend fun isDeletedSinceForShare(authId: Uuid, deviceUuid: Uuid, since: Instant): Boolean
    suspend fun deleteMarkedBefore(cutoff: Instant)
}
