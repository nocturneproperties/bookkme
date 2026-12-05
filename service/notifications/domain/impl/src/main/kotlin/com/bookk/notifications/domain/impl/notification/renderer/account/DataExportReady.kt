package com.bookk.notifications.domain.impl.notification.renderer.account

import com.bookk.notifications.domain.impl.notification.EmailNotification
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.PushNotification
import com.bookk.notifications.domain.impl.notification.PushSubject
import com.bookk.notifications.domain.impl.notification.TextNotification
import com.bookk.notifications.domain.impl.notification.renderer.BUSINESS_DATA_EXPORT_PUSH_KEY_PREFIX
import com.bookk.notifications.domain.impl.notification.renderer.BUSINESS_ID_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.DATA_EXPORT_PUSH_KEY
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalized
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import com.bookk.server.business.client.api.event.BusinessEvent
import com.bookk.server.user.client.api.event.UserEvent
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

private const val PERSONAL_KEY_PREFIX = "account.data_export_ready"
private const val BUSINESS_KEY_PREFIX = "account.business_data_export_ready"

internal val UserEvent.DataExportReady.notification: NotificationParameters
    get() = exportReadyNotification(
        keyPrefix = PERSONAL_KEY_PREFIX,
        expiresAt = expiresAt,
        subject = pushSubject(key = DATA_EXPORT_PUSH_KEY, type = PERSONAL_KEY_PREFIX),
    )

internal val BusinessEvent.ExportReady.notification: NotificationParameters
    get() = exportReadyNotification(
        keyPrefix = BUSINESS_KEY_PREFIX,
        expiresAt = expiresAt,
        subject = pushSubject(
            key = "$BUSINESS_DATA_EXPORT_PUSH_KEY_PREFIX$businessId",
            type = BUSINESS_KEY_PREFIX,
            data = mapOf(BUSINESS_ID_DATA_KEY to businessId.toString()),
        ),
    )

private fun exportReadyNotification(
    keyPrefix: String,
    expiresAt: Instant,
    subject: PushSubject,
): NotificationParameters {
    return NotificationParameters(
        type = NotificationType.ACCOUNT,
        push = { language ->
            PushNotification(
                title = message(language, "$keyPrefix.push.title"),
                body = message(language, "$keyPrefix.push.body", expiresAt.formatLocalized(TimeZone.UTC, language)),
                subject = subject,
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$keyPrefix.email.subject"),
                body = message(language, "$keyPrefix.email.body", expiresAt.formatLocalized(TimeZone.UTC, language)),
            )
        },
        text = { language ->
            TextNotification(
                message(language, "$keyPrefix.text.body", expiresAt.formatLocalized(TimeZone.UTC, language)),
            )
        },
    )
}
