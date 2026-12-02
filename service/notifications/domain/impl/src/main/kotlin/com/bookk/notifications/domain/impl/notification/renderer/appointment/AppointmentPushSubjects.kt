package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.notifications.domain.impl.notification.PushSubject
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import kotlin.uuid.Uuid

internal const val APPOINTMENT_REQUEST_ID_DATA_KEY = "appointmentRequestId"
private const val APPOINTMENT_ID_DATA_KEY = "appointmentId"
private const val APPOINTMENT_KEY_PREFIX = "appointment:"
private const val APPOINTMENT_REQUEST_KEY_PREFIX = "appointment_request:"

internal fun appointmentPushSubject(appointmentId: Uuid, type: String): PushSubject {
    return pushSubject(
        key = "$APPOINTMENT_KEY_PREFIX$appointmentId",
        type = type,
        data = mapOf(APPOINTMENT_ID_DATA_KEY to appointmentId.toString()),
    )
}

internal fun appointmentRequestPushSubject(requestId: Uuid, type: String): PushSubject {
    return pushSubject(
        key = "$APPOINTMENT_REQUEST_KEY_PREFIX$requestId",
        type = type,
        data = mapOf(APPOINTMENT_REQUEST_ID_DATA_KEY to requestId.toString()),
    )
}
