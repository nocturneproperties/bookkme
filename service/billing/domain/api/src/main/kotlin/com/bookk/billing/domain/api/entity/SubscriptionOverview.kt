package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class SubscriptionOverview(
    @ProtoNumber(1) val entitlement: Entitlement,
    @ProtoNumber(2) val subscriptions: List<Subscription>,
    @ProtoNumber(3) val purchaseAccountId: Uuid,
) {
    companion object {
        fun stub(
            entitlement: Entitlement = Entitlement.stub(),
            subscriptions: List<Subscription> = emptyList(),
            purchaseAccountId: Uuid = Uuid.random(),
        ): SubscriptionOverview {
            return SubscriptionOverview(entitlement, subscriptions, purchaseAccountId)
        }
    }
}
