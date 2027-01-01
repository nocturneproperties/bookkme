package com.bookk.server.billing.client.api.export

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class BillingUserDataExport(
    @ProtoNumber(1) val purchaseAccountId: Uuid?,
    @ProtoNumber(2) val subscriptions: List<SubscriptionExport>,
) {
    @Serializable
    data class SubscriptionExport(
        @ProtoNumber(1) val store: String,
        @ProtoNumber(2) val tier: String,
        @ProtoNumber(3) val period: String,
        @ProtoNumber(4) val status: String,
        @ProtoNumber(5) val trial: Boolean,
        @ProtoNumber(6) val renews: Boolean,
        @ProtoNumber(7) val periodEndsAt: Instant,
        @ProtoNumber(8) val graceEndsAt: Instant?,
        @ProtoNumber(9) val endedAt: Instant?,
    ) {
        companion object {
            fun stub(
                store: String = "APP_STORE",
                tier: String = "solo",
                period: String = "MONTHLY",
                status: String = "ACTIVE",
                trial: Boolean = false,
                renews: Boolean = true,
                periodEndsAt: Instant = Instant.fromEpochMilliseconds(0),
                graceEndsAt: Instant? = null,
                endedAt: Instant? = null,
            ): SubscriptionExport {
                return SubscriptionExport(
                    store,
                    tier,
                    period,
                    status,
                    trial,
                    renews,
                    periodEndsAt,
                    graceEndsAt,
                    endedAt,
                )
            }
        }
    }

    companion object {
        fun stub(
            purchaseAccountId: Uuid? = Uuid.random(),
            subscriptions: List<SubscriptionExport> = emptyList(),
        ): BillingUserDataExport {
            return BillingUserDataExport(purchaseAccountId, subscriptions)
        }
    }
}
