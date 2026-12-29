package com.bookk.core.data.eventstreaming

import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.trace.Trace

fun Trace.nextAt(event: Event<String>): Trace {
    return next(stepOf(event))
}

fun Trace.Key.startAt(event: Event<String>): Trace {
    return start(stepOf(event))
}

private fun stepOf(event: Event<String>): String {
    return "event:${event.idempotencyKey}"
}
