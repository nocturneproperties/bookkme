package com.bookk.auth.domain.api.delete_account.operation

interface HandleRequestedAccountDeletions {
    suspend operator fun invoke(): Result<Unit>
}
