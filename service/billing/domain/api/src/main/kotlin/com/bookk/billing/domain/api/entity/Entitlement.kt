package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant

@Serializable
data class Entitlement(
    @ProtoNumber(1) val subscriptionNeeded: Boolean,
    @ProtoNumber(2) val benefits: Benefits,
    @ProtoNumber(3) val until: Instant?,
) {
    companion object {
        val NONE = Entitlement(subscriptionNeeded = true, benefits = Benefits.NONE, until = null)
        val EVERYTHING = Entitlement(subscriptionNeeded = false, benefits = Benefits.EVERYTHING, until = null)

        fun stub(
            subscriptionNeeded: Boolean = true,
            benefits: Benefits = Benefits.stub(),
            until: Instant? = Instant.fromEpochMilliseconds(0),
        ): Entitlement {
            return Entitlement(subscriptionNeeded, benefits, until)
        }
    }
}
