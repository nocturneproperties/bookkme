package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.notifications.domain.impl.notification.EmailNotification
import com.bookk.notifications.domain.impl.notification.FREE_CHANNELS
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.PushNotification
import com.bookk.notifications.domain.impl.notification.TextNotification
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalizedTime
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.server.appointments.client.api.event.AppointmentEvent

private const val KEY_PREFIX = "appointment.employee_reminder"

internal val AppointmentEvent.EmployeeReminder.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.BUSINESS_REMINDER,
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
        priorityChannels = FREE_CHANNELS,
    )

private fun AppointmentEvent.EmployeeReminder.body(language: Language, form: String): String {
    val time = from.formatLocalizedTime(timeZone, language)
    if (serviceNames.isEmpty()) return message(language, "$KEY_PREFIX.$form.body", businessName, time)
    return message(language, "$KEY_PREFIX.$form.body_with_services", serviceNames.servicesText(), businessName, time)
}
