package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class SubscriptionTier(
    @ProtoNumber(1) val id: String,
    @ProtoNumber(2) val order: Int,
    @ProtoNumber(3) val benefits: Benefits,
    @ProtoNumber(4) val appStore: AppStoreProducts,
    @ProtoNumber(5) val googlePlay: GooglePlayProducts,
) {
    companion object {
        fun stub(
            id: String = "solo",
            order: Int = 1,
            benefits: Benefits = Benefits.stub(),
            appStore: AppStoreProducts = AppStoreProducts.stub(),
            googlePlay: GooglePlayProducts = GooglePlayProducts.stub(),
        ): SubscriptionTier {
            return SubscriptionTier(id, order, benefits, appStore, googlePlay)
        }
    }
}
