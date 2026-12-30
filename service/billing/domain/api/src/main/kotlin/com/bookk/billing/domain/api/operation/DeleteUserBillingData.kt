package com.bookk.billing.domain.api.operation

import kotlin.uuid.Uuid

interface DeleteUserBillingData {
    suspend operator fun invoke(userId: Uuid): Result<Unit>
}
