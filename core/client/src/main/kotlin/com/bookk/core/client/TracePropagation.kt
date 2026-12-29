package com.bookk.core.client

import com.bookk.core.trace.Trace
import com.bookk.core.trace.TraceHeaders
import io.ktor.client.plugins.api.createClientPlugin

internal val TracePropagation = createClientPlugin("TracePropagation") {
    onRequest { request, _ ->
        Trace.current()?.let { request.headers[TraceHeaders.INTERNAL_TRACE] = it.toString() }
    }
}
