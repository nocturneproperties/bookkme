package com.bookk.auth.domain.datasource

import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryAttempt

interface AccountRecoveryDataSource {
    suspend fun saveAttempt(requestId: String, attempt: AccountRecoveryAttempt)
    suspend fun getAttempt(requestId: String): AccountRecoveryAttempt?
}
