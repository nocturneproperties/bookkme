package com.bookk.notifications.domain.impl.notification

import com.bookk.core.domain.entity.Language
import com.bookk.notifications.domain.api.entity.CommunicationChannel

internal class NotificationParameters(
    val type: NotificationType,
    val push: (Language) -> PushNotification,
    val email: (Language) -> EmailNotification,
    val text: (Language) -> TextNotification,
    val priorityChannels: Set<CommunicationChannel> = emptySet(),
    val needsRealEmail: Boolean = false,
    val mustBeEmailed: Boolean = false,
)

internal val FREE_CHANNELS = setOf(CommunicationChannel.PUSH_NOTIFICATIONS, CommunicationChannel.TELEGRAM)

internal class PushNotification(
    val title: String,
    val body: String,
    val subject: PushSubject,
)

internal class PushSubject(
    val key: String,
    val data: Map<String, String>,
)

internal class DataPush(
    val type: NotificationType,
    val data: Map<String, String>,
)

internal class EmailNotification(
    val subject: String,
    val body: String,
    val link: String? = null,
)

internal class TextNotification(
    val text: String,
)

internal enum class NotificationType {
    PERSONAL_APPOINTMENT,
    PERSONAL_REMINDER,
    BUSINESS_APPOINTMENT,
    BUSINESS_REMINDER,
    BUSINESS_SCHEDULE,
    EMPLOYEE,
    ACCOUNT,
}
