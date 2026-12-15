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

private const val KEY_PREFIX = "appointment.request_updated"

internal val AppointmentEvent.RequestUpdated.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.PERSONAL_APPOINTMENT,
        push = { language ->
            PushNotification(
                title = message(language, "$KEY_PREFIX.push.title"),
                body = body(language, "push"),
                subject = appointmentRequestPushSubject(requestId, businessId, KEY_PREFIX),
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

private fun AppointmentEvent.RequestUpdated.body(language: Language, form: String): String {
    val whenText = from.formatLocalized(timeZone, language)
    val change = when {
        employeeChanged -> "specialist"
        from == previousFrom && servicesChanged && serviceNames.isNotEmpty() -> "services"
        else -> "moved"
    }
    if (serviceNames.isEmpty()) return message(language, "$KEY_PREFIX.$form.$change", businessName, whenText)
    val services = serviceNames.servicesText()
    if (change == "services") return message(language, "$KEY_PREFIX.$form.services", businessName, whenText, services)
    return message(language, "$KEY_PREFIX.$form.${change}_with_services", services, businessName, whenText)
}
