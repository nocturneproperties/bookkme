package com.bookk.billing.domain.api.operation

import com.bookk.billing.domain.api.entity.Entitlement
import kotlin.uuid.Uuid

interface GetEntitlement {
    suspend operator fun invoke(userId: Uuid): Result<Entitlement>
}
