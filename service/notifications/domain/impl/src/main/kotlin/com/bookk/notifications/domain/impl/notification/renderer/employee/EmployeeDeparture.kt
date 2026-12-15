package com.bookk.notifications.domain.impl.notification.renderer.employee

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
import com.bookk.notifications.domain.impl.notification.renderer.formatLocalized
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import com.bookk.server.business.client.api.event.BusinessEvent
import kotlin.uuid.Uuid

private const val LEAVING_KEY_PREFIX = "employee.leaving"
private const val STAYING_KEY_PREFIX = "employee.staying"

internal val BusinessEvent.EmployeeLeaving.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.BUSINESS_APPOINTMENT,
        push = { language ->
            PushNotification(
                title = message(language, "$LEAVING_KEY_PREFIX.push.title"),
                body = message(language, "$LEAVING_KEY_PREFIX.push.body", employeeName, businessName, date(language)),
                subject = departureSubject(LEAVING_KEY_PREFIX, businessId, employeeId),
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$LEAVING_KEY_PREFIX.email.subject", employeeName, businessName),
                body = message(language, "$LEAVING_KEY_PREFIX.email.body", employeeName, businessName, date(language)),
            )
        },
        text = { language ->
            TextNotification(
                message(language, "$LEAVING_KEY_PREFIX.text.body", employeeName, businessName, date(language)),
            )
        },
    )

internal val BusinessEvent.EmployeeStaying.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.BUSINESS_APPOINTMENT,
        push = { language ->
            PushNotification(
                title = message(language, "$STAYING_KEY_PREFIX.push.title"),
                body = message(language, "$STAYING_KEY_PREFIX.push.body", employeeName, businessName),
                subject = departureSubject(STAYING_KEY_PREFIX, businessId, employeeId),
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$STAYING_KEY_PREFIX.email.subject", employeeName, businessName),
                body = message(language, "$STAYING_KEY_PREFIX.email.body", employeeName, businessName),
            )
        },
        text = { language ->
            TextNotification(message(language, "$STAYING_KEY_PREFIX.text.body", employeeName, businessName))
        },
    )

private fun BusinessEvent.EmployeeLeaving.date(language: Language): String {
    return leavesAt.formatLocalized(timeZone, language)
}

private fun departureSubject(type: String, businessId: Uuid, employeeId: Uuid): PushSubject {
    return pushSubject(
        key = "$EMPLOYEE_PUSH_KEY_PREFIX$employeeId",
        type = type,
        data = mapOf(
            BUSINESS_ID_DATA_KEY to businessId.toString(),
            EMPLOYEE_ID_DATA_KEY to employeeId.toString(),
        ),
    )
}
