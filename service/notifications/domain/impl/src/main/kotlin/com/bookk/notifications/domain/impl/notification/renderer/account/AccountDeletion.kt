package com.bookk.notifications.domain.impl.notification.renderer.account

import com.bookk.notifications.domain.impl.notification.EmailNotification
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.PushNotification
import com.bookk.notifications.domain.impl.notification.TextNotification
import com.bookk.notifications.domain.impl.notification.renderer.ACCOUNT_DELETION_PUSH_KEY
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalized
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import com.bookk.server.auth.client.AuthEvent
import kotlinx.datetime.TimeZone

private const val CANCELLED_KEY_PREFIX = "account.deletion_cancelled"

private val AuthEvent.AccountDeletionScheduled.keyPrefix: String
    get() = if (reminder) "account.deletion_reminder" else "account.deletion_scheduled"

internal val AuthEvent.AccountDeletionScheduled.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.ACCOUNT,
        push = { language ->
            PushNotification(
                title = message(language, "$keyPrefix.push.title"),
                body = message(language, "$keyPrefix.push.body", deletesAt.formatLocalized(TimeZone.UTC, language)),
                subject = pushSubject(ACCOUNT_DELETION_PUSH_KEY, keyPrefix),
            )
        },
        email = { language ->
            val deletionDate = deletesAt.formatLocalized(TimeZone.UTC, language)
            EmailNotification(
                subject = message(language, "$keyPrefix.email.subject", deletionDate),
                body = message(language, "$keyPrefix.email.body", deletionDate),
            )
        },
        text = { language ->
            TextNotification(
                message(language, "$keyPrefix.text.body", deletesAt.formatLocalized(TimeZone.UTC, language)),
            )
        },
    )

internal val AuthEvent.AccountDeletionCancelled.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.ACCOUNT,
        push = { language ->
            PushNotification(
                title = message(language, "$CANCELLED_KEY_PREFIX.push.title"),
                body = message(language, "$CANCELLED_KEY_PREFIX.push.body"),
                subject = pushSubject(ACCOUNT_DELETION_PUSH_KEY, CANCELLED_KEY_PREFIX),
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$CANCELLED_KEY_PREFIX.email.subject"),
                body = message(language, "$CANCELLED_KEY_PREFIX.email.body"),
            )
        },
        text = { language ->
            TextNotification(message(language, "$CANCELLED_KEY_PREFIX.text.body"))
        },
    )
