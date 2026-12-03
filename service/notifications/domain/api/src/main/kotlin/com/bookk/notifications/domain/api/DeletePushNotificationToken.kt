package com.bookk.notifications.domain.api

import kotlin.uuid.Uuid

interface DeletePushNotificationToken {
    suspend operator fun invoke(authId: Uuid, deviceUuid: Uuid): Result<Unit>
}
