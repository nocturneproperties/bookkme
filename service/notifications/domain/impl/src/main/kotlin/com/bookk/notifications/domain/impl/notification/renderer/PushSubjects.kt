package com.bookk.notifications.domain.impl.notification.renderer

import com.bookk.notifications.domain.impl.notification.PushSubject

internal const val PUSH_TYPE_DATA_KEY = "type"

internal fun pushSubject(key: String, type: String, data: Map<String, String> = emptyMap()): PushSubject {
    return PushSubject(key = key, data = mapOf(PUSH_TYPE_DATA_KEY to type) + data)
}
