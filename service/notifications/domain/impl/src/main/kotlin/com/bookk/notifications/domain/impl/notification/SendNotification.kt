package com.bookk.notifications.domain.impl.notification

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.notifications.domain.api.entity.CommunicationChannel
import com.bookk.notifications.domain.datasource.DeviceDataSource
import com.bookk.notifications.domain.datasource.NotificationSettingsDataSource
import com.bookk.notifications.domain.datasource.NotificationTargetDataSource
import com.bookk.notifications.domain.impl.channel.NotificationSender
import library.email.EmailSendError
import library.email.PlaceholderEmail
import org.slf4j.LoggerFactory
import kotlin.uuid.Uuid

internal class SendNotification(
    private val settingsDataSource: NotificationSettingsDataSource,
    private val targetDataSource: NotificationTargetDataSource,
    private val deviceDataSource: DeviceDataSource,
    private val senders: Map<CommunicationChannel, NotificationSender>,
    private val transactionManager: TransactionManager,
) {

    private val logger = LoggerFactory.getLogger(SendNotification::class.java)

    suspend operator fun invoke(to: Uuid, notification: NotificationParameters): Result<Unit> = runSuspendCatching {
        val channels = transactionManager.transactionOrThrow { deliveryChannels(to, notification) }
        val emailFirst = notification.mustBeEmailed && CommunicationChannel.EMAIL in channels
        if (emailFirst) requireEmailed(to, notification)
        val remaining = if (emailFirst) channels - CommunicationChannel.EMAIL else channels
        remaining.forEach { channel -> senders[channel]?.send(to, notification) }
    }

    private suspend fun requireEmailed(to: Uuid, notification: NotificationParameters) {
        senders[CommunicationChannel.EMAIL]
            ?.send(to, notification)
            ?.onFailure { if (it !is EmailSendError.Undeliverable) throw it }
    }

    private suspend fun deliveryChannels(
        userId: Uuid,
        notification: NotificationParameters,
    ): Set<CommunicationChannel> {
        if (notification.needsRealEmail && !hasDeliverableEmail(userId)) return emptySet()

        val channels = channelsFor(userId, notification.type)
        val priorityChannels = channels
            .filter { it in notification.priorityChannels }
            .filterTo(mutableSetOf()) { reaches(userId, it) }
        return priorityChannels.ifEmpty { channels - notification.priorityChannels }
    }

    private suspend fun reaches(userId: Uuid, channel: CommunicationChannel): Boolean {
        return when (channel) {
            CommunicationChannel.TELEGRAM -> targetDataSource.hasTelegram(userId)
            CommunicationChannel.PUSH_NOTIFICATIONS -> hasPushToken(userId)
            CommunicationChannel.EMAIL -> hasDeliverableEmail(userId)
        }
    }

    private suspend fun hasPushToken(userId: Uuid): Boolean {
        return deviceDataSource.getByUserId(userId).any { it.notificationToken != null }
    }

    private suspend fun channelsFor(userId: Uuid, type: NotificationType): Set<CommunicationChannel> {
        val settings = settingsDataSource.getByUserId(userId)
        if (settings == null) {
            logger.info("User {} has no notification settings, so a {} notification is dropped", userId, type)
            return emptySet()
        }
        if (!settings.allows(type)) return emptySet()
        return settings.enabledChannels() + mandatoryChannels(userId, type)
    }

    private suspend fun mandatoryChannels(userId: Uuid, type: NotificationType): Set<CommunicationChannel> {
        return when (type) {
            NotificationType.ACCOUNT -> accountChannels(userId)

            NotificationType.PERSONAL_APPOINTMENT,
            NotificationType.PERSONAL_REMINDER,
            NotificationType.BUSINESS_APPOINTMENT,
            NotificationType.BUSINESS_REMINDER,
            NotificationType.BUSINESS_SCHEDULE,
            NotificationType.EMPLOYEE,
            -> emptySet()
        }
    }

    private suspend fun accountChannels(userId: Uuid): Set<CommunicationChannel> {
        if (hasDeliverableEmail(userId)) return setOf(CommunicationChannel.EMAIL)
        return setOf(CommunicationChannel.EMAIL, CommunicationChannel.TELEGRAM)
    }

    private suspend fun hasDeliverableEmail(userId: Uuid): Boolean {
        val email = targetDataSource.getEmail(userId) ?: return false
        return !PlaceholderEmail.isPlaceholder(email)
    }
}
