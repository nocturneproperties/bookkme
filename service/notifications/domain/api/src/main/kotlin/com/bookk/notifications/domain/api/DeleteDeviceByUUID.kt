package com.bookk.notifications.domain.api

import kotlin.time.Instant
import kotlin.uuid.Uuid

interface DeleteDeviceByUUID {
    suspend operator fun invoke(authId: Uuid, deviceUUID: Uuid, deletedAt: Instant): Result<Unit>
}
