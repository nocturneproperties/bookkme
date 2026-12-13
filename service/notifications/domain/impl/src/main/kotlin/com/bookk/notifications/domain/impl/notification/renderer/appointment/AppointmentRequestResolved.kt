package com.bookk.notifications.domain.impl.notification.renderer.appointment

import com.bookk.notifications.domain.impl.notification.DataPush
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.renderer.APPOINTMENT_REQUEST_ID_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.PUSH_TYPE_DATA_KEY
import com.bookk.notifications.domain.impl.notification.renderer.REQUEST_RESOLVED_PUSH_TYPE
import com.bookk.server.appointments.client.api.event.AppointmentEvent

internal val AppointmentEvent.RequestResolved.push: DataPush
    get() = DataPush(
        type = NotificationType.BUSINESS_APPOINTMENT,
        data = mapOf(
            PUSH_TYPE_DATA_KEY to REQUEST_RESOLVED_PUSH_TYPE,
            APPOINTMENT_REQUEST_ID_DATA_KEY to requestId.toString(),
        ),
    )
