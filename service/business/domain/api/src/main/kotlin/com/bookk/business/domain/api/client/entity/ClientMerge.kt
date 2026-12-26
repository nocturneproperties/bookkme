package com.bookk.business.domain.api.client.entity

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class ClientMerge(
    val businessId: Uuid,
    val fromClientId: Uuid,
    val toClientId: Uuid,
    val fromClientSuspendedAt: Instant?,
) {
    companion object {
        fun stub(
            businessId: Uuid = Uuid.random(),
            fromClientId: Uuid = Uuid.random(),
            toClientId: Uuid = Uuid.random(),
            fromClientSuspendedAt: Instant? = null,
        ): ClientMerge {
            return ClientMerge(businessId, fromClientId, toClientId, fromClientSuspendedAt)
        }
    }
}
