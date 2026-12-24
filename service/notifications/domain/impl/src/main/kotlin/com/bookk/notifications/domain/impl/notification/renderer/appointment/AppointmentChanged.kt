package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.notifications.domain.impl.notification.EmailNotification
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.PushNotification
import com.bookk.notifications.domain.impl.notification.TextNotification
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalized
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.server.appointments.client.api.event.AppointmentEvent

private const val KEY_PREFIX = "appointment.changed"

internal val AppointmentEvent.Changed.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.PERSONAL_APPOINTMENT,
        push = { language ->
            PushNotification(
                title = message(language, "$KEY_PREFIX.push.title"),
                body = body(language, "push"),
                subject = appointmentPushSubject(appointmentId, businessId, KEY_PREFIX),
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$KEY_PREFIX.email.subject", businessName),
                body = body(language, "email"),
            )
        },
        text = { language -> TextNotification(body(language, "text")) },
    )

private fun AppointmentEvent.Changed.body(language: Language, form: String): String {
    val whenText = from.formatLocalized(timeZone, language)
    val keepsTime = from == previousFrom
    if (serviceNames.isEmpty()) return message(language, "$KEY_PREFIX.$form.moved", businessName, whenText)
    val services = serviceNames.servicesText()
    if (keepsTime && servicesChanged) {
        return message(language, "$KEY_PREFIX.$form.services", businessName, whenText, services)
    }
    return message(language, "$KEY_PREFIX.$form.moved_with_services", services, businessName, whenText)
}
