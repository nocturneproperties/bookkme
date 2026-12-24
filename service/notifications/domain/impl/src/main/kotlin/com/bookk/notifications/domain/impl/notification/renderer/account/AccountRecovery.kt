package com.bookk.notifications.domain.impl.notification.renderer.account

import com.bookk.notifications.domain.impl.notification.EmailNotification
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.PushNotification
import com.bookk.notifications.domain.impl.notification.TextNotification
import com.bookk.notifications.domain.impl.notification.renderer.ACCOUNT_RECOVERY_PUSH_KEY
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalized
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import com.bookk.server.auth.client.AuthEvent
import kotlinx.datetime.TimeZone

private const val RECOVERED_KEY_PREFIX = "account.access_restored"
private const val OPENED_KEY_PREFIX = "account.recovery_opened"

internal val AuthEvent.AccountRecovered.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.ACCOUNT,
        push = { language ->
            PushNotification(
                title = message(language, "$RECOVERED_KEY_PREFIX.push.title"),
                body = message(language, "$RECOVERED_KEY_PREFIX.push.body"),
                subject = pushSubject(ACCOUNT_RECOVERY_PUSH_KEY, RECOVERED_KEY_PREFIX),
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$RECOVERED_KEY_PREFIX.email.subject"),
                body = message(language, "$RECOVERED_KEY_PREFIX.email.body"),
            )
        },
        text = { language ->
            TextNotification(message(language, "$RECOVERED_KEY_PREFIX.text.body"))
        },
    )

internal val AuthEvent.AccountRecoveryOpened.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.ACCOUNT,
        push = { language ->
            val end = allowedUntil.formatLocalized(TimeZone.UTC, language)
            PushNotification(
                title = message(language, "$OPENED_KEY_PREFIX.push.title"),
                body = message(language, "$OPENED_KEY_PREFIX.push.body", end),
                subject = pushSubject(ACCOUNT_RECOVERY_PUSH_KEY, OPENED_KEY_PREFIX),
            )
        },
        email = { language ->
            val end = allowedUntil.formatLocalized(TimeZone.UTC, language)
            EmailNotification(
                subject = message(language, "$OPENED_KEY_PREFIX.email.subject"),
                body = message(language, "$OPENED_KEY_PREFIX.email.body", end),
            )
        },
        text = { language ->
            val end = allowedUntil.formatLocalized(TimeZone.UTC, language)
            TextNotification(message(language, "$OPENED_KEY_PREFIX.text.body", end))
        },
        needsRealEmail = true,
    )
