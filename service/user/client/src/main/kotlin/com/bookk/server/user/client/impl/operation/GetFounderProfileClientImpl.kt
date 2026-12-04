package com.bookk.server.user.client.impl.operation

import com.bookk.core.client.bodyOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.server.user.client.impl.UserRouting
import com.bookk.user.domain.api.entity.FounderProfile
import com.bookk.user.domain.api.operation.GetFounderProfile
import io.ktor.client.HttpClient
import io.ktor.client.plugins.resources.get
import kotlin.uuid.Uuid

internal class GetFounderProfileClientImpl(
    private val httpClient: HttpClient,
) : GetFounderProfile {

    override suspend fun invoke(userId: Uuid): Result<FounderProfile> = runSuspendCatching {
        httpClient.get(UserRouting.Api.Internal.User.Founder(id = userId)).bodyOrThrow()
    }
}
