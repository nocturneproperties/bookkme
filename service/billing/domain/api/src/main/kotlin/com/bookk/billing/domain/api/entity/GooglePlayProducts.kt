package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class GooglePlayProducts(
    @ProtoNumber(1) val productId: String,
    @ProtoNumber(2) val monthlyBasePlanId: String,
    @ProtoNumber(3) val yearlyBasePlanId: String,
    @ProtoNumber(4) val trialOfferId: String,
) {
    companion object {
        fun stub(
            productId: String = "online_booking_one",
            monthlyBasePlanId: String = "monthly",
            yearlyBasePlanId: String = "yearly",
            trialOfferId: String = "free-trial",
        ): GooglePlayProducts {
            return GooglePlayProducts(productId, monthlyBasePlanId, yearlyBasePlanId, trialOfferId)
        }
    }
}
