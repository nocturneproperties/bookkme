package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.core.domain.entity.Language
import com.bookk.notifications.domain.impl.notification.EmailNotification
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.PushNotification
import com.bookk.notifications.domain.impl.notification.PushSubject
import com.bookk.notifications.domain.impl.notification.TextNotification
import com.bookk.notifications.domain.impl.notification.renderer.BUSINESS_ID_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.EMPLOYEE_ID_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.EMPLOYEE_PUSH_KEY_PREFIX
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.notifications.domain.impl.notification.renderer.pluralMessage
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import com.bookk.server.appointments.client.api.event.AppointmentEvent

private const val KEY_PREFIX = "appointment.left_without_employee"

internal val AppointmentEvent.LeftWithoutEmployee.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.BUSINESS_APPOINTMENT,
        push = { language ->
            PushNotification(
                title = message(language, "$KEY_PREFIX.push.title"),
                body = summary(language),
                subject = employeeSubject(),
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$KEY_PREFIX.email.subject", businessName),
                body = summaryWithAdvice(language),
            )
        },
        text = { language -> TextNotification(summaryWithAdvice(language)) },
    )

private fun AppointmentEvent.LeftWithoutEmployee.summaryWithAdvice(language: Language): String {
    return "${summary(language)} ${message(language, "$KEY_PREFIX.advice")}"
}

private fun AppointmentEvent.LeftWithoutEmployee.summary(language: Language): String {
    val intro = message(language, "$KEY_PREFIX.intro", businessName)
    val counts = pluralMessage(language, countsKey(), appointmentCount, "requests" to requestCount)
    return "$intro $counts"
}

private fun AppointmentEvent.LeftWithoutEmployee.countsKey(): String {
    return when {
        requestCount == 0 -> "$KEY_PREFIX.count.appointments"
        appointmentCount == 0 -> "$KEY_PREFIX.count.requests"
        else -> "$KEY_PREFIX.count.both"
    }
}

private fun AppointmentEvent.LeftWithoutEmployee.employeeSubject(): PushSubject {
    return pushSubject(
        key = "$EMPLOYEE_PUSH_KEY_PREFIX$employeeId",
        type = KEY_PREFIX,
        data = mapOf(
            BUSINESS_ID_DATA_KEY to businessId.toString(),
            EMPLOYEE_ID_DATA_KEY to employeeId.toString(),
        ),
    )
}
