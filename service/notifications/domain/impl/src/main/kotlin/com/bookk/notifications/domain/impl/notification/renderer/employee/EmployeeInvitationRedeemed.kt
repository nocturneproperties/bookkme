package com.bookk.notifications.domain.impl.notification.renderer.employee

import com.bookk.notifications.domain.impl.notification.EmailNotification
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.PushNotification
import com.bookk.notifications.domain.impl.notification.PushSubject
import com.bookk.notifications.domain.impl.notification.TextNotification
import com.bookk.notifications.domain.impl.notification.renderer.message
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import com.bookk.server.business.client.api.event.BusinessEvent
import kotlin.uuid.Uuid

private const val KEY_PREFIX = "employee.invitation_redeemed"
private const val PUSH_KEY_PREFIX = "employee:"
private const val BUSINESS_ID_DATA_KEY = "businessId"
private const val EMPLOYEE_ID_DATA_KEY = "employeeId"

internal val BusinessEvent.EmployeeInvitationRedeemed.notification: NotificationParameters
    get() = NotificationParameters(
        type = NotificationType.EMPLOYEE,
        push = { language ->
            PushNotification(
                title = message(language, "$KEY_PREFIX.push.title"),
                body = message(language, "$KEY_PREFIX.push.body", employeeName, businessName),
                subject = employeeId?.let { employeePushSubject(it) },
            )
        },
        email = { language ->
            EmailNotification(
                subject = message(language, "$KEY_PREFIX.email.subject", employeeName),
                body = message(language, "$KEY_PREFIX.email.body", employeeName, businessName),
            )
        },
        text = { language ->
            TextNotification(message(language, "$KEY_PREFIX.text.body", employeeName, businessName))
        },
    )

private fun BusinessEvent.EmployeeInvitationRedeemed.employeePushSubject(employeeId: Uuid): PushSubject {
    return pushSubject(
        key = "$PUSH_KEY_PREFIX$employeeId",
        type = KEY_PREFIX,
        data = mapOf(
            BUSINESS_ID_DATA_KEY to businessId.toString(),
            EMPLOYEE_ID_DATA_KEY to employeeId.toString(),
        ),
    )
}
