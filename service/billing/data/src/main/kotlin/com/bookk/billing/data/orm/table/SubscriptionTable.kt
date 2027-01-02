package com.bookk.billing.data.orm.table

import com.bookk.billing.domain.api.entity.SubscriptionPeriod
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.core.data.database.BaseUUIDTable
import org.jetbrains.exposed.v1.datetime.timestamp

internal object SubscriptionTable : BaseUUIDTable("subscription") {
    private const val MAX_SEALED_SOURCE_ID_BYTES = 4096

    val userId = reference("user_id", SubscriptionOwnerTable.userId)
    val subscriptionSource = enumerationByName<SubscriptionSource>("source", 16)
    val sourceIdIndex = char("source_id_index", 44)
    val sealedSourceId = binary("source_id_encrypted", MAX_SEALED_SOURCE_ID_BYTES)
    val masterKeyVersion = integer("master_key_version")
    val tierId = varchar("tier_id", 32)
    val period = enumerationByName<SubscriptionPeriod>("period", 16)
    val status = enumerationByName<SubscriptionStatus>("status", 16)
    val trial = bool("trial")
    val renews = bool("renews")
    val periodEndsAt = timestamp("period_ends_at").index()
    val graceEndsAt = timestamp("grace_ends_at").nullable()
    val endedAt = timestamp("ended_at").nullable()
    val readAt = timestamp("read_at")
    val recoverable = bool("recoverable").default(false)
    val awaitsAcknowledgement = bool("awaits_acknowledgement").default(false)

    init {
        uniqueIndex(subscriptionSource, sourceIdIndex)
    }
}
