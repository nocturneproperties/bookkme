package com.bookk.billing.data.datasource

import com.bookk.billing.data.orm.table.SubscriptionOwnerTable
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.datasource.SubscriptionOwner
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.core.data.DataSource
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.Query
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SubscriptionOwnerDataSourceImpl : DataSource(), SubscriptionOwnerDataSource {

    override suspend fun getOrCreatePurchaseAccountId(userId: Uuid): Uuid = dbQuery {
        readPurchaseAccountId(userId) ?: createAndLock(userId).purchaseAccountId
    }

    override suspend fun getOrCreateForUpdate(userId: Uuid): SubscriptionOwner = dbQuery {
        createAndLock(userId)
    }

    override suspend fun getForUpdate(userId: Uuid): SubscriptionOwner? = dbQuery {
        lock(userId)
    }

    override suspend fun findPurchaseAccountId(userId: Uuid): Uuid? = dbQuery {
        readPurchaseAccountId(userId)
    }

    override suspend fun findUserId(purchaseAccountId: Uuid): Uuid? = dbQuery {
        SubscriptionOwnerTable
            .select(SubscriptionOwnerTable.userId)
            .where { SubscriptionOwnerTable.purchaseAccountId eq purchaseAccountId }
            .singleOrNull()
            ?.get(SubscriptionOwnerTable.userId)
    }

    override suspend fun getUserIdsWithEndedEntitlement(now: Instant, limit: Int): List<Uuid> = dbQuery {
        SubscriptionOwnerTable
            .select(SubscriptionOwnerTable.userId)
            .where { SubscriptionOwnerTable.announcedUntil lessEq now }
            .orderBy(SubscriptionOwnerTable.announcedUntil)
            .limit(limit)
            .map { it[SubscriptionOwnerTable.userId] }
    }

    override suspend fun saveAnnounced(userId: Uuid, entitlement: Entitlement) = dbQuery<Unit> {
        SubscriptionOwnerTable.update({ SubscriptionOwnerTable.userId eq userId }) {
            it.setAnnounced(entitlement)
        }
    }

    override suspend fun replaceEndedEntitlement(
        userId: Uuid,
        entitlement: Entitlement,
        now: Instant,
    ): Boolean = dbQuery {
        val isOwner = SubscriptionOwnerTable.userId eq userId
        SubscriptionOwnerTable.update({ isOwner and (SubscriptionOwnerTable.announcedUntil lessEq now) }) {
            it.setAnnounced(entitlement)
        } > 0
    }

    override suspend fun delete(userId: Uuid) = dbQuery<Unit> {
        SubscriptionOwnerTable.deleteWhere { SubscriptionOwnerTable.userId eq userId }
    }

    private fun readPurchaseAccountId(userId: Uuid): Uuid? {
        return selectOwner(userId).singleOrNull()?.get(SubscriptionOwnerTable.purchaseAccountId)
    }

    private fun UpdateBuilder<*>.setAnnounced(entitlement: Entitlement) {
        this[SubscriptionOwnerTable.announcedEntitlement] = ProtoBuf.encodeToByteArray(entitlement)
        this[SubscriptionOwnerTable.announcedUntil] = entitlement.until
    }

    private fun createAndLock(userId: Uuid): SubscriptionOwner {
        SubscriptionOwnerTable.insertIgnore {
            it[SubscriptionOwnerTable.userId] = userId
            it[purchaseAccountId] = Uuid.random()
        }
        return requireNotNull(lock(userId))
    }

    private fun lock(userId: Uuid): SubscriptionOwner? {
        return selectOwner(userId).forUpdate().singleOrNull()?.toOwner()
    }

    private fun selectOwner(userId: Uuid): Query {
        return SubscriptionOwnerTable.selectAll().where { SubscriptionOwnerTable.userId eq userId }
    }

    private fun ResultRow.toOwner(): SubscriptionOwner {
        val announced = this[SubscriptionOwnerTable.announcedEntitlement]
        return SubscriptionOwner(
            userId = this[SubscriptionOwnerTable.userId],
            purchaseAccountId = this[SubscriptionOwnerTable.purchaseAccountId],
            announced = announced?.let { ProtoBuf.decodeFromByteArray<Entitlement>(it) } ?: Entitlement.NONE,
        )
    }
}
