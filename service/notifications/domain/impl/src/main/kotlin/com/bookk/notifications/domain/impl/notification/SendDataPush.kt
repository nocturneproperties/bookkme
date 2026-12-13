package com.bookk.notifications.domain.impl.notification

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.notifications.domain.api.entity.CommunicationChannel
import com.bookk.notifications.domain.datasource.NotificationSettingsDataSource
import com.bookk.notifications.domain.impl.channel.DataPushSender
import org.slf4j.LoggerFactory
import kotlin.uuid.Uuid

internal class SendDataPush(
    private val settingsDataSource: NotificationSettingsDataSource,
    private val dataPushSender: DataPushSender,
    private val transactionManager: TransactionManager,
) {

    private val logger = LoggerFactory.getLogger(SendDataPush::class.java)

    suspend operator fun invoke(to: Uuid, push: DataPush): Result<Unit> = runSuspendCatching {
        val allowed = transactionManager.transactionOrThrow { pushAllowed(to, push.type) }
        if (allowed) dataPushSender.sendData(to, push).getOrThrow()
    }

    private suspend fun pushAllowed(userId: Uuid, type: NotificationType): Boolean {
        val settings = settingsDataSource.getByUserId(userId)
        if (settings == null) {
            logger.info("User {} has no notification settings, so a {} data push is dropped", userId, type)
            return false
        }
        return settings.allows(type) && CommunicationChannel.PUSH_NOTIFICATIONS in settings.enabledChannels()
    }
}
