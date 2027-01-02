package com.bookk.billing.data.orm.entity

import com.bookk.billing.data.orm.table.SubscriptionTable
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.core.data.DecoratorUuidEntityClass
import library.encryption.WrappedKey
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.dao.UuidEntity
import kotlin.time.Clock
import kotlin.time.Instant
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
    var readAt by SubscriptionTable.readAt
    var recoverable by SubscriptionTable.recoverable
    var awaitsAcknowledgement by SubscriptionTable.awaitsAcknowledgement
    var updatedAt by SubscriptionTable.updatedAt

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
            readAt: Instant,
            recoverable: Boolean,
            awaitsAcknowledgement: Boolean,
        ): SubscriptionEntity {
            return new(subscription.id) {
                this.userId = userId
                this.sourceIdIndex = sourceIdIndex
                this.sealedSourceId = sealedSourceId.bytes
                masterKeyVersion = sealedSourceId.masterKeyVersion
                source = subscription.source
                writeState(subscription, readAt, recoverable, awaitsAcknowledgement)
            }
        }

        fun findByIdAndUpdate(
            subscription: Subscription,
            readAt: Instant,
            recoverable: Boolean,
            awaitsAcknowledgement: Boolean,
        ) {
            findByIdAndUpdate(subscription.id) {
                it.writeState(subscription, readAt, recoverable, awaitsAcknowledgement)
                it.updatedAt = Clock.System.now()
            }
        }

        fun findBySourceId(source: SubscriptionSource, sourceIdIndex: String): SubscriptionEntity? {
            val isSameSource = SubscriptionTable.subscriptionSource eq source
            return find { isSameSource and (SubscriptionTable.sourceIdIndex eq sourceIdIndex) }.singleOrNull()
        }

        fun findByUserId(userId: Uuid): List<SubscriptionEntity> {
            return find { SubscriptionTable.userId eq userId }.toList()
        }

        fun findByUserIds(userIds: List<Uuid>): List<SubscriptionEntity> {
            return find { SubscriptionTable.userId inList userIds }.toList()
        }

        private fun SubscriptionEntity.writeState(
            subscription: Subscription,
            readAt: Instant,
            recoverable: Boolean,
            awaitsAcknowledgement: Boolean,
        ) {
            tierId = subscription.tierId
            period = subscription.period
            status = subscription.status
            trial = subscription.trial
            renews = subscription.renews
            periodEndsAt = subscription.periodEndsAt
            graceEndsAt = subscription.graceEndsAt
            endedAt = subscription.endedAt
            this.readAt = readAt
            this.recoverable = recoverable
            this.awaitsAcknowledgement = awaitsAcknowledgement
        }
    }
}
