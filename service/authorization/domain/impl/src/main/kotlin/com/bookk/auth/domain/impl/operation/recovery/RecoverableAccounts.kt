package com.bookk.auth.domain.impl.operation.recovery

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.BusinessError
import com.bookk.server.user.client.UserClient
import com.bookk.server.user.client.api.UserSnapshot
import io.ktor.http.HttpStatusCode
import kotlin.time.Clock

internal class RecoverableAccounts(
    private val userClient: UserClient,
    private val accountDataSource: AccountDataSource,
    private val transactionManager: TransactionManager,
) {

    suspend fun findByEmail(email: String): RecoverableAccount? {
        val user = userClient.getUserByEmail(email).getOrElse { failure ->
            if (failure.isNotFound()) return null
            throw failure
        }
        val account = getAccount(user) ?: return null

        return RecoverableAccount(user, account).takeIf { account.isRecoveryOpenAt(Clock.System.now()) }
    }

    private suspend fun getAccount(user: UserSnapshot): Authentication? = transactionManager.transactionOrThrow {
        accountDataSource.getAuthRecordByUserId(user.id)
    }

    private fun Throwable.isNotFound(): Boolean {
        return this is BusinessError && statusCode == HttpStatusCode.NotFound.value
    }
}

internal class RecoverableAccount(
    val user: UserSnapshot,
    val account: Authentication,
)
