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
import com.bookk.server.appointments.client.api.event.ReassignmentRole

private const val CLIENT_KEY_PREFIX = "appointment.reassigned"
private const val EMPLOYEE_KEY_PREFIX = "appointment.assigned"
private const val PREVIOUS_EMPLOYEE_KEY_PREFIX = "appointment.unassigned"

internal val AppointmentEvent.Reassigned.notification: NotificationParameters
    get() = when (role) {
        ReassignmentRole.CLIENT -> notification(NotificationType.PERSONAL_APPOINTMENT, CLIENT_KEY_PREFIX)

        ReassignmentRole.EMPLOYEE -> notification(NotificationType.BUSINESS_APPOINTMENT, EMPLOYEE_KEY_PREFIX)

        ReassignmentRole.PREVIOUS_EMPLOYEE ->
            notification(NotificationType.BUSINESS_APPOINTMENT, PREVIOUS_EMPLOYEE_KEY_PREFIX)
    }

private fun AppointmentEvent.Reassigned.notification(
    type: NotificationType,
    keyPrefix: String,
): NotificationParameters {
    return NotificationParameters(
        type = type,
        push = { language ->
            PushNotification(
                title = message(language, "$keyPrefix.push.title"),
                body = body(language, keyPrefix, "push"),
                subject = appointmentPushSubject(appointmentId, businessId, keyPrefix),
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$keyPrefix.email.subject", businessName),
                body = body(language, keyPrefix, "email"),
            )
        },
        text = { language -> TextNotification(body(language, keyPrefix, "text")) },
    )
}

private fun AppointmentEvent.Reassigned.body(language: Language, keyPrefix: String, form: String): String {
    val whenText = from.formatLocalized(timeZone, language)
    if (serviceNames.isEmpty()) return message(language, "$keyPrefix.$form.body", businessName, whenText)
    val services = serviceNames.servicesText()
    return message(language, "$keyPrefix.$form.body_with_services", services, businessName, whenText)
}
