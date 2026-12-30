package com.bookk.billing.data.datasource

import com.bookk.billing.data.orm.table.SubscriptionOwnerTable
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.core.data.DataSource
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Query
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import kotlin.uuid.Uuid

internal class SubscriptionOwnerDataSourceImpl : DataSource(), SubscriptionOwnerDataSource {

    override suspend fun getOrCreatePurchaseAccountId(userId: Uuid): Uuid = dbQuery {
        findPurchaseAccountId(userId) ?: createPurchaseAccountId(userId)
    }

    private fun findPurchaseAccountId(userId: Uuid): Uuid? {
        return selectPurchaseAccountId(userId)
            .singleOrNull()
            ?.get(SubscriptionOwnerTable.purchaseAccountId)
    }

    private fun createPurchaseAccountId(userId: Uuid): Uuid {
        SubscriptionOwnerTable.insertIgnore {
            it[SubscriptionOwnerTable.userId] = userId
            it[purchaseAccountId] = Uuid.random()
        }
        return selectPurchaseAccountId(userId)
            .forUpdate()
            .single()[SubscriptionOwnerTable.purchaseAccountId]
    }

    private fun selectPurchaseAccountId(userId: Uuid): Query {
        return SubscriptionOwnerTable
            .select(SubscriptionOwnerTable.purchaseAccountId)
            .where { SubscriptionOwnerTable.userId eq userId }
    }
}
