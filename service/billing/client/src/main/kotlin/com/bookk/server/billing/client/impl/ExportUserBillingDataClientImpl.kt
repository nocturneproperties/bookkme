package com.bookk.server.billing.client.impl

import com.bookk.core.client.bodyOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.server.billing.client.api.export.BillingUserDataExport
import com.bookk.server.billing.client.api.export.ExportUserBillingData
import io.ktor.client.HttpClient
import io.ktor.client.plugins.resources.get
import kotlin.uuid.Uuid

internal class ExportUserBillingDataClientImpl(
    private val httpClient: HttpClient,
) : ExportUserBillingData {

    override suspend fun invoke(userId: Uuid): Result<BillingUserDataExport> = runSuspendCatching {
        httpClient.get(BillingRouting.Api.Internal.Export.User(userId = userId)).bodyOrThrow()
    }
}
