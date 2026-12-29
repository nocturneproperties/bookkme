package com.bookk.notifications.data.orm.table

import com.bookk.core.data.database.BaseUUIDTable
import org.jetbrains.exposed.v1.datetime.timestamp

object NotificationTelegramTargetTable : BaseUUIDTable("notification_telegram_targets") {
    val userId = uuid("user_id")
    val telegramTagEncrypted = binary("telegram_tag_encrypted", 1100)
    val sourceUpdatedAt = timestamp("source_updated_at").nullable()

    init {
        uniqueIndex(userId)
    }
}
