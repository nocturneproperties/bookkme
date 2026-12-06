package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.notifications.domain.impl.notification.EmailNotification
import com.bookk.notifications.domain.impl.notification.FREE_CHANNELS
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.PushNotification
import com.bookk.notifications.domain.impl.notification.PushSubject
import com.bookk.notifications.domain.impl.notification.TextNotification
import com.bookk.notifications.domain.impl.notification.renderer.APPOINTMENT_DAY_PUSH_KEY_PREFIX
import com.bookk.notifications.domain.impl.notification.renderer.BUSINESS_ID_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.DATE_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalizedTime
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.notifications.domain.impl.notification.renderer.pluralMessage
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import com.bookk.server.appointments.client.api.event.AppointmentEvent

private const val KEY_PREFIX = "appointment.employee_day_summary"

internal val AppointmentEvent.EmployeeDaySummary.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.BUSINESS_SCHEDULE,
        push = { language ->
            PushNotification(
                title = message(language, "$KEY_PREFIX.push.title"),
                body = body(language, "push"),
                subject = daySubject(),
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

private fun AppointmentEvent.EmployeeDaySummary.body(language: Language, form: String): String {
    return pluralMessage(
        language,
        "$KEY_PREFIX.$form.body",
        appointmentCount,
        "business" to businessName,
        "time" to firstStart.formatLocalizedTime(timeZone, language),
    )
}

private fun AppointmentEvent.EmployeeDaySummary.daySubject(): PushSubject {
    return pushSubject(
        key = "$APPOINTMENT_DAY_PUSH_KEY_PREFIX$businessId:$date",
        type = KEY_PREFIX,
        data = mapOf(BUSINESS_ID_DATA_KEY to businessId.toString(), DATE_DATA_KEY to date.toString()),
    )
}
