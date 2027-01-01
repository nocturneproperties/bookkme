package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class Benefits(
    @ProtoNumber(1) val features: List<String>,
    @ProtoNumber(2) val maxBusinesses: Int?,
    @ProtoNumber(3) val maxEmployees: Int?,
) {
    companion object {
        val NONE = Benefits(features = emptyList(), maxBusinesses = 0, maxEmployees = null)
        val EVERYTHING = Benefits(SubscriptionFeatures.ALL, maxBusinesses = null, maxEmployees = null)

        fun stub(
            features: List<String> = listOf(SubscriptionFeatures.ONLINE_BOOKING),
            maxBusinesses: Int? = 1,
            maxEmployees: Int? = 1,
        ): Benefits {
            return Benefits(features, maxBusinesses, maxEmployees)
        }
    }
}
