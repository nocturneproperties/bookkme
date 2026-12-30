package com.bookk.server.billing.client.api.export

import kotlin.uuid.Uuid

interface ExportUserBillingData {
    suspend operator fun invoke(userId: Uuid): Result<BillingUserDataExport>
}
