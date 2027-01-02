package com.bookk.billing.domain.datasource

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionPeriod
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import kotlin.time.Instant
import kotlin.uuid.Uuid

data class StoreSubscription(
    val purchaseAccountId: Uuid?,
    val tierId: String,
    val period: SubscriptionPeriod,
    val status: SubscriptionStatus,
    val trial: Boolean,
    val renews: Boolean,
    val periodEndsAt: Instant,
    val graceEndsAt: Instant?,
    val endedAt: Instant?,
    val recoverable: Boolean,
    val replacedSourceId: SourceSubscriptionId?,
    val awaitsAcknowledgement: Boolean,
) {
    fun toSubscription(id: Uuid, source: SubscriptionSource, endedAt: Instant?): Subscription {
        return Subscription(
            id = id,
            source = source,
            tierId = tierId,
            period = period,
            status = status,
            trial = trial,
            renews = renews,
            periodEndsAt = periodEndsAt,
            graceEndsAt = graceEndsAt,
            endedAt = endedAt,
        )
    }

    companion object {
        fun stub(
            purchaseAccountId: Uuid? = null,
            tierId: String = "solo",
            period: SubscriptionPeriod = SubscriptionPeriod.MONTHLY,
            status: SubscriptionStatus = SubscriptionStatus.ACTIVE,
            trial: Boolean = false,
            renews: Boolean = true,
            periodEndsAt: Instant = Instant.fromEpochMilliseconds(0),
            graceEndsAt: Instant? = null,
            endedAt: Instant? = null,
            recoverable: Boolean = false,
            replacedSourceId: SourceSubscriptionId? = null,
            awaitsAcknowledgement: Boolean = false,
        ): StoreSubscription {
            return StoreSubscription(
                purchaseAccountId,
                tierId,
                period,
                status,
                trial,
                renews,
                periodEndsAt,
                graceEndsAt,
                endedAt,
                recoverable,
                replacedSourceId,
                awaitsAcknowledgement,
            )
        }
    }
}
