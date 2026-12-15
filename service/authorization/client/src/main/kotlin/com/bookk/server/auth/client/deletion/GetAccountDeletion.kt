package com.bookk.server.auth.client.deletion

import kotlin.uuid.Uuid

interface GetAccountDeletion {
    suspend operator fun invoke(userId: Uuid): Result<AccountDeletionStatus>
}
