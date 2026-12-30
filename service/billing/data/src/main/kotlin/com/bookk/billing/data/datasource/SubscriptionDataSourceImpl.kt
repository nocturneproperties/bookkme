package com.bookk.billing.data.datasource

import com.bookk.billing.data.orm.entity.SubscriptionEntity
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.datasource.SourceSubscriptionId
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.core.data.DataSource
import library.encryption.BlindIndex
import library.encryption.KeyWrapper
import kotlin.uuid.Uuid

internal class SubscriptionDataSourceImpl(
    private val keyWrapper: KeyWrapper,
    private val blindIndex: BlindIndex,
) : DataSource(), SubscriptionDataSource {

    override suspend fun getAll(userId: Uuid): List<Subscription> = dbQuery {
        SubscriptionEntity.findByUserId(userId).map { it.toDomain() }
    }

    override suspend fun create(userId: Uuid, subscription: Subscription, sourceId: SourceSubscriptionId) =
        dbQuery<Unit> {
            SubscriptionEntity.new(
                userId = userId,
                subscription = subscription,
                sourceIdIndex = blindIndex.of(sourceId.value),
                sealedSourceId = keyWrapper.wrap(subscription.id, sourceId.value.encodeToByteArray()),
            )
        }
}
