package com.bookk.auth.domain.api.delete_account.entity

import kotlin.uuid.Uuid

data class RequestedAccountDeletion(
    val authId: Uuid,
    val userId: Uuid,
    val request: DeletionRequest,
    val deletionHold: Boolean,
) {
    val isReady: Boolean
        get() = request == DeletionRequest.CANCEL || (request == DeletionRequest.SCHEDULE && !deletionHold)

    companion object {
        fun stub(
            authId: Uuid = Uuid.random(),
            userId: Uuid = Uuid.random(),
            request: DeletionRequest = DeletionRequest.SCHEDULE,
            deletionHold: Boolean = false,
        ): RequestedAccountDeletion {
            return RequestedAccountDeletion(authId, userId, request, deletionHold)
        }
    }
}
