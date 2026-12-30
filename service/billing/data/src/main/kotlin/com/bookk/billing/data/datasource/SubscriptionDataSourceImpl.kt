package com.bookk.billing.data.datasource

import com.bookk.billing.data.orm.entity.SubscriptionEntity
import com.bookk.billing.data.orm.table.SubscriptionTable
import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.datasource.SourceReference
import com.bookk.billing.domain.datasource.StoredSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.core.data.DataSource
import library.encryption.BlindIndex
import library.encryption.KeyWrapper
import library.encryption.WrappedKey
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SubscriptionDataSourceImpl(
    private val keyWrapper: KeyWrapper,
    private val blindIndex: BlindIndex,
) : DataSource(), SubscriptionDataSource {

    override suspend fun getAll(userId: Uuid): List<Subscription> = dbQuery {
        SubscriptionEntity
            .findByUserId(userId)
            .map { it.toDomain() }
    }

    override suspend fun getAllOf(userIds: List<Uuid>): Map<Uuid, List<Subscription>> = dbQuery {
        if (userIds.isEmpty()) return@dbQuery emptyMap()

        SubscriptionEntity
            .findByUserIds(userIds)
            .groupBy({ it.userId }, { it.toDomain() })
    }

    override suspend fun find(
        source: SubscriptionSource,
        sourceId: SourceSubscriptionId,
    ): StoredSubscription? = dbQuery {
        SubscriptionEntity.findBySourceId(source, blindIndex.of(sourceId.value))?.let {
            StoredSubscription(it.userId, it.toDomain(), it.readAt)
        }
    }

    override suspend fun getOverdueIds(since: Instant, now: Instant): List<Uuid> = dbQuery {
        SubscriptionTable
            .select(SubscriptionTable.id)
            .where {
                (SubscriptionTable.status neq SubscriptionStatus.EXPIRED) and
                    (SubscriptionTable.periodEndsAt greater since) and
                    (SubscriptionTable.periodEndsAt lessEq now)
            }
            .map { it[SubscriptionTable.id].value }
    }

    override suspend fun findSourceReference(id: Uuid): SourceReference? = dbQuery {
        SubscriptionEntity.findById(id)?.let { SourceReference(it.source, openSourceId(it)) }
    }

    override suspend fun create(
        userId: Uuid,
        subscription: Subscription,
        sourceId: SourceSubscriptionId,
        readAt: Instant,
    ) = dbQuery<Unit> {
        SubscriptionEntity.new(
            userId = userId,
            subscription = subscription,
            sourceIdIndex = blindIndex.of(sourceId.value),
            sealedSourceId = keyWrapper.wrap(subscription.id, sourceId.value.encodeToByteArray()),
            readAt = readAt,
        )
    }

    override suspend fun update(subscription: Subscription, readAt: Instant) = dbQuery<Unit> {
        SubscriptionEntity.findByIdAndUpdate(subscription, readAt)
    }

    override suspend fun deleteAll(userId: Uuid) = dbQuery<Unit> {
        SubscriptionTable.deleteWhere { SubscriptionTable.userId eq userId }
    }

    private fun openSourceId(entity: SubscriptionEntity): SourceSubscriptionId {
        val sealed = WrappedKey(entity.sealedSourceId, entity.masterKeyVersion)
        return SourceSubscriptionId(keyWrapper.unwrap(entity.id.value, sealed).decodeToString())
    }
}
