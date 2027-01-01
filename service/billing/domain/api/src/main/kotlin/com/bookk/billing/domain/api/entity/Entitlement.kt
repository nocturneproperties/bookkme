package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant

@Serializable
data class Entitlement(
    @ProtoNumber(1) val benefits: Benefits,
    @ProtoNumber(2) val until: Instant?,
) {
    companion object {
        val NONE = Entitlement(benefits = Benefits.NONE, until = null)
        val EVERYTHING = Entitlement(benefits = Benefits.EVERYTHING, until = null)

        fun stub(
            benefits: Benefits = Benefits.stub(),
            until: Instant? = Instant.fromEpochMilliseconds(0),
        ): Entitlement {
            return Entitlement(benefits, until)
        }
    }
}
