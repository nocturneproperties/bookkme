package com.bookk.auth.domain.api.recovery.operation

interface AnnounceAccountRecovery {
    suspend operator fun invoke(): Result<Unit>
}
