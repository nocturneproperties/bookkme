package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.trace.Trace
import org.apache.kafka.common.header.Headers

internal const val TRACE_HEADER = "trace"

internal fun Headers.addTrace(trace: Trace) {
    add(TRACE_HEADER, trace.toString().encodeToByteArray())
}

internal fun Headers.trace(): Trace? {
    return Trace.parse(lastHeader(TRACE_HEADER)?.value()?.decodeToString())
}
