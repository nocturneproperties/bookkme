package com.bookk.notifications.domain.api

import com.bookk.core.domain.entity.Language
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface CreateDeviceEntry {
    suspend operator fun invoke(
        deviceUUID: Uuid,
        authId: Uuid,
        userId: Uuid,
        language: Language,
        createdAt: Instant,
    ): Result<Unit>
}
