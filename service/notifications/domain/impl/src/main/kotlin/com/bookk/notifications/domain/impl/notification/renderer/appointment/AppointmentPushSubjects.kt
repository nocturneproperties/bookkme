package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.notifications.domain.impl.notification.PushSubject
import com.bookk.notifications.domain.impl.notification.renderer.APPOINTMENT_ID_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.APPOINTMENT_PUSH_KEY_PREFIX
import com.bookk.notifications.domain.impl.notification.renderer.APPOINTMENT_REQUEST_ID_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.APPOINTMENT_REQUEST_PUSH_KEY_PREFIX
import com.bookk.notifications.domain.impl.notification.renderer.BUSINESS_ID_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.pushSubject
import kotlin.uuid.Uuid

internal fun appointmentPushSubject(appointmentId: Uuid, businessId: Uuid?, type: String): PushSubject {
    return pushSubject(
        key = "$APPOINTMENT_PUSH_KEY_PREFIX$appointmentId",
        type = type,
        data = mapOf(APPOINTMENT_ID_DATA_KEY to appointmentId.toString()) + businessData(businessId),
    )
}

internal fun appointmentRequestPushSubject(requestId: Uuid, businessId: Uuid?, type: String): PushSubject {
    return pushSubject(
        key = "$APPOINTMENT_REQUEST_PUSH_KEY_PREFIX$requestId",
        type = type,
        data = mapOf(APPOINTMENT_REQUEST_ID_DATA_KEY to requestId.toString()) + businessData(businessId),
    )
}

private fun businessData(businessId: Uuid?): Map<String, String> {
    return businessId?.let { mapOf(BUSINESS_ID_DATA_KEY to it.toString()) }.orEmpty()
}
