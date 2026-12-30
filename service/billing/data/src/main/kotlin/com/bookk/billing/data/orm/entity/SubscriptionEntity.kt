package com.bookk.billing.data.orm.entity

import com.bookk.billing.data.orm.table.SubscriptionTable
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.core.data.DecoratorUuidEntityClass
import library.encryption.WrappedKey
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.dao.UuidEntity
import kotlin.uuid.Uuid

internal class SubscriptionEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    var userId by SubscriptionTable.userId
    var source by SubscriptionTable.subscriptionSource
    var sourceIdIndex by SubscriptionTable.sourceIdIndex
    var sealedSourceId by SubscriptionTable.sealedSourceId
    var masterKeyVersion by SubscriptionTable.masterKeyVersion
    var tierId by SubscriptionTable.tierId
    var period by SubscriptionTable.period
    var status by SubscriptionTable.status
    var trial by SubscriptionTable.trial
    var renews by SubscriptionTable.renews
    var periodEndsAt by SubscriptionTable.periodEndsAt
    var graceEndsAt by SubscriptionTable.graceEndsAt
    var endedAt by SubscriptionTable.endedAt

    fun toDomain(): Subscription {
        return Subscription(
            id = id.value,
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

    companion object : DecoratorUuidEntityClass<SubscriptionEntity>(SubscriptionTable) {
        fun new(
            userId: Uuid,
            subscription: Subscription,
            sourceIdIndex: String,
            sealedSourceId: WrappedKey,
        ): SubscriptionEntity {
            return new(subscription.id) {
                this.userId = userId
                this.sourceIdIndex = sourceIdIndex
                this.sealedSourceId = sealedSourceId.bytes
                masterKeyVersion = sealedSourceId.masterKeyVersion
                source = subscription.source
                tierId = subscription.tierId
                period = subscription.period
                status = subscription.status
                trial = subscription.trial
                renews = subscription.renews
                periodEndsAt = subscription.periodEndsAt
                graceEndsAt = subscription.graceEndsAt
                endedAt = subscription.endedAt
            }
        }

        fun findByUserId(userId: Uuid): List<SubscriptionEntity> {
            return find { SubscriptionTable.userId eq userId }.toList()
        }
    }
}
