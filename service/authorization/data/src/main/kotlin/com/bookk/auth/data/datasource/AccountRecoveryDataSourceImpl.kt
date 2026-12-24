package com.bookk.auth.data.datasource

import com.bookk.auth.domain.api.recovery.entity.AccountRecoveryAttempt
import com.bookk.auth.domain.datasource.AccountRecoveryDataSource
import com.bookk.core.data.DataSource
import com.bookk.core.data.cache.CacheClient
import com.bookk.core.data.cache.get
import com.bookk.core.data.cache.set
import kotlin.time.Duration.Companion.minutes

internal class AccountRecoveryDataSourceImpl(
    private val cacheClient: CacheClient<String>,
) : DataSource(), AccountRecoveryDataSource {

    override suspend fun saveAttempt(requestId: String, attempt: AccountRecoveryAttempt): Unit = mapExceptions {
        cacheClient.set(attemptKey(requestId), attempt, ATTEMPT_LIFETIME)
    }

    override suspend fun getAttempt(requestId: String): AccountRecoveryAttempt? = mapExceptions {
        cacheClient.get<String, AccountRecoveryAttempt>(attemptKey(requestId))
    }

    private fun attemptKey(requestId: String): String {
        return "$KEY_PREFIX:$requestId"
    }

    private companion object {
        const val KEY_PREFIX = "account-recovery"
        val ATTEMPT_LIFETIME = 10.minutes
    }
}
