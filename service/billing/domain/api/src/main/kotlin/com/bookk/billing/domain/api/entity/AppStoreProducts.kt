package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class AppStoreProducts(
    @ProtoNumber(1) val monthlyProductId: String,
    @ProtoNumber(2) val yearlyProductId: String,
) {
    companion object {
        fun stub(
            monthlyProductId: String = "online_booking_one.monthly",
            yearlyProductId: String = "online_booking_one.yearly",
        ): AppStoreProducts {
            return AppStoreProducts(monthlyProductId, yearlyProductId)
        }
    }
}
