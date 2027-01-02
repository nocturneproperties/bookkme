package com.bookk.billing.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class Subscription(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val source: SubscriptionSource,
    @ProtoNumber(3) val tierId: String,
    @ProtoNumber(4) val period: SubscriptionPeriod,
    @ProtoNumber(5) val status: SubscriptionStatus,
    @ProtoNumber(6) val trial: Boolean,
    @ProtoNumber(7) val renews: Boolean,
    @ProtoNumber(8) val periodEndsAt: Instant,
    @ProtoNumber(9) val graceEndsAt: Instant?,
    @ProtoNumber(10) val endedAt: Instant?,
) {
    fun accessEndsAt(): Instant {
        val storeGraceEnd = periodEndsAt + STORE_GRACE_PERIOD
        return when {
            status == SubscriptionStatus.EXPIRED -> endedAt ?: periodEndsAt
            status == SubscriptionStatus.GRACE -> (graceEndsAt ?: storeGraceEnd) + TIME_TO_ASK_THE_STORE
            renews -> storeGraceEnd
            else -> periodEndsAt + TIME_TO_ASK_THE_STORE
        }
    }

    fun isActiveAt(now: Instant): Boolean {
        return status != SubscriptionStatus.EXPIRED && now < accessEndsAt()
    }

    fun asOf(now: Instant): Subscription {
        return if (isActiveAt(now) || status == SubscriptionStatus.EXPIRED) {
            this
        } else {
            copy(status = SubscriptionStatus.EXPIRED, endedAt = accessEndsAt())
        }
    }

    fun replacedAt(moment: Instant): Subscription {
        return copy(
            status = SubscriptionStatus.EXPIRED,
            renews = false,
            endedAt = minOf(periodEndsAt, moment),
        )
    }

    companion object {
        val STORE_GRACE_PERIOD = 16.days
        private val TIME_TO_ASK_THE_STORE = 2.days

        fun stub(
            id: Uuid = Uuid.random(),
            source: SubscriptionSource = SubscriptionSource.APP_STORE,
            tierId: String = "solo",
            period: SubscriptionPeriod = SubscriptionPeriod.MONTHLY,
            status: SubscriptionStatus = SubscriptionStatus.ACTIVE,
            trial: Boolean = false,
            renews: Boolean = true,
            periodEndsAt: Instant = Instant.fromEpochMilliseconds(0),
            graceEndsAt: Instant? = null,
            endedAt: Instant? = null,
        ): Subscription {
            return Subscription(id, source, tierId, period, status, trial, renews, periodEndsAt, graceEndsAt, endedAt)
        }
    }
}
