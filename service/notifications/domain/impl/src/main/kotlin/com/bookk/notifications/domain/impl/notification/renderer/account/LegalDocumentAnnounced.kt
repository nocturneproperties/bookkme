package com.bookk.notifications.domain.impl.notification.renderer.account

import com.bookk.core.domain.entity.Language
import com.bookk.notifications.domain.impl.notification.EmailNotification
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.PushNotification
import com.bookk.notifications.domain.impl.notification.PushSubject
import com.bookk.notifications.domain.impl.notification.TextNotification
import com.bookk.notifications.domain.impl.notification.renderer.LEGAL_DOCUMENT_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.LEGAL_DOCUMENT_PUSH_KEY_PREFIX
import com.bookk.notifications.domain.impl.notification.renderer.LEGAL_DOCUMENT_URL_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.LEGAL_DOCUMENT_VERSION_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalizedDate
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import com.bookk.server.user.client.api.event.UserEvent
import com.bookk.user.domain.api.entity.LegalDocument
import kotlinx.datetime.TimeZone

private const val KEY_PREFIX = "account.legal_document_announced"

internal val UserEvent.LegalDocumentAnnounced.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.ACCOUNT,
        push = { language ->
            PushNotification(
                title = message(language, "$KEY_PREFIX.push.title", titleIn(language)),
                body = message(language, "$KEY_PREFIX.push.body", effectiveDateIn(language)),
                subject = subject,
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$KEY_PREFIX.email.subject", titleIn(language)),
                body = descriptionIn(language, "$KEY_PREFIX.email.body"),
                link = url,
            )
        },
        text = { language ->
            TextNotification(descriptionIn(language, "$KEY_PREFIX.text.body"))
        },
        mustBeEmailed = true,
    )

private val UserEvent.LegalDocumentAnnounced.subject: PushSubject
    get() = pushSubject(
        key = "$LEGAL_DOCUMENT_PUSH_KEY_PREFIX${document.name}",
        type = KEY_PREFIX,
        data = mapOf(
            LEGAL_DOCUMENT_DATA_KEY to document.name,
            LEGAL_DOCUMENT_VERSION_DATA_KEY to version,
            LEGAL_DOCUMENT_URL_DATA_KEY to url,
        ),
    )

private fun UserEvent.LegalDocumentAnnounced.descriptionIn(language: Language, key: String): String {
    return message(language, key, titleIn(language), effectiveDateIn(language), url, changes.textIn(language))
}

private fun UserEvent.LegalDocumentAnnounced.titleIn(language: Language): String {
    val name = when (document) {
        LegalDocument.PRIVACY_POLICY -> "privacy_policy"
        LegalDocument.TERMS_OF_SERVICE -> "terms_of_service"
        LegalDocument.DATA_PROCESSING_AGREEMENT -> "data_processing_agreement"
    }
    return message(language, "legal_document.$name")
}

private fun UserEvent.LegalDocumentAnnounced.effectiveDateIn(language: Language): String {
    return effectiveAt.formatLocalizedDate(TimeZone.UTC, language)
}
