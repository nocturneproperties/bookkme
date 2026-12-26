package com.bookk.auth.domain.api.delete_account.entity

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class PendingAccountDeletion(
    val authId: Uuid,
    val userId: Uuid,
    val deletesAt: Instant,
    val reminder: DeletionReminder,
    val deletionHold: Boolean,
    val request: DeletionRequest,
) {
    companion object {
        fun stub(
            authId: Uuid = Uuid.random(),
            userId: Uuid = Uuid.random(),
            deletesAt: Instant = Instant.fromEpochMilliseconds(0),
            reminder: DeletionReminder = DeletionReminder.NONE,
            deletionHold: Boolean = false,
            request: DeletionRequest = DeletionRequest.NONE,
        ): PendingAccountDeletion {
            return PendingAccountDeletion(authId, userId, deletesAt, reminder, deletionHold, request)
        }
    }
}

enum class DeletionReminder {
    NONE,
    TWO_DAYS,
    ONE_DAY,
}
