package com.bookk.server.auth.client.impl

import com.bookk.core.client.bodyOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.server.auth.client.deletion.AccountDeletionStatus
import com.bookk.server.auth.client.deletion.GetAccountDeletion
import io.ktor.client.HttpClient
import io.ktor.client.plugins.resources.get
import kotlin.uuid.Uuid

internal class GetAccountDeletionClientImpl(
    private val httpClient: HttpClient,
) : GetAccountDeletion {

    override suspend fun invoke(userId: Uuid): Result<AccountDeletionStatus> = runSuspendCatching {
        httpClient.get(AuthRouting.Api.Internal.AccountDeletion(userId = userId)).bodyOrThrow()
    }
}
