package com.bookk.notifications.domain.impl.notification.renderer.appointment

internal fun List<String>.servicesText(): String {
    return groupingBy { it }.eachCount().entries.joinToString(", ") { (name, count) ->
        if (count == 1) name else "$name ×$count"
    }
}
