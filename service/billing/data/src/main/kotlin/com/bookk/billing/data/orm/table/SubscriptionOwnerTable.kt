package com.bookk.billing.data.orm.table

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.timestamp
import kotlin.time.Clock

internal object SubscriptionOwnerTable : Table("subscription_owner") {
    val userId = uuid("user_id")
    val purchaseAccountId = uuid("purchase_account_id").uniqueIndex()
    val createdAt = timestamp("created_at").clientDefault { Clock.System.now() }

    override val primaryKey = PrimaryKey(userId)
}
