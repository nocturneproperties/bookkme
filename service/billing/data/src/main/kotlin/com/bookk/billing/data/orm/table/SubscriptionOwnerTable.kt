package com.bookk.billing.data.orm.table

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.timestamp
import kotlin.time.Clock

internal object SubscriptionOwnerTable : Table("subscription_owner") {
    private const val MAX_ENTITLEMENT_BYTES = 1024

    val userId = uuid("user_id")
    val purchaseAccountId = uuid("purchase_account_id").uniqueIndex()
    val announcedEntitlement = binary("announced_entitlement", MAX_ENTITLEMENT_BYTES).nullable()
    val announcedUntil = timestamp("announced_until").nullable().index()
    val createdAt = timestamp("created_at").clientDefault { Clock.System.now() }

    override val primaryKey = PrimaryKey(userId)
}
