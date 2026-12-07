package com.bookk.notifications.domain.impl.notification

import com.bookk.notifications.domain.api.entity.CommunicationChannel
import com.bookk.notifications.domain.api.entity.NotificationSettings

internal fun NotificationSettings.enabledChannels(): Set<CommunicationChannel> {
    return channels.filter { it.enabled }.mapTo(mutableSetOf()) { it.channel }
}

internal fun NotificationSettings.allows(type: NotificationType): Boolean {
    return when (type) {
        NotificationType.PERSONAL_APPOINTMENT -> personal.appointments

        NotificationType.PERSONAL_REMINDER -> personal.reminders

        NotificationType.BUSINESS_APPOINTMENT -> business.appointments

        NotificationType.BUSINESS_REMINDER -> business.reminders

        NotificationType.BUSINESS_SCHEDULE -> business.schedule

        // Employee invitations are account-level and actionable, so they are not user-suppressible.
        // They still only go out through the channels the user has enabled.
        NotificationType.EMPLOYEE -> true

        NotificationType.ACCOUNT -> true
    }
}
