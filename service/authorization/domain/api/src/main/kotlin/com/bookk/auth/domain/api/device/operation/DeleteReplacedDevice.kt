package com.bookk.auth.domain.api.device.operation

import kotlin.time.Instant
import kotlin.uuid.Uuid

interface DeleteReplacedDevice {
    suspend operator fun invoke(authId: Uuid, deviceUuid: Uuid, replacedAt: Instant): Result<Unit>
}
