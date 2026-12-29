package com.bookk.core.service

import com.bookk.core.trace.Trace
import com.bookk.core.trace.TraceHeaders
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.auth.principal
import io.ktor.server.engine.handleFailure
import io.ktor.server.request.header
import io.ktor.server.request.path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

private const val INTERNAL_PATH_PREFIX = "/api/internal/"
private const val STEP_ID_LENGTH = 16
private val SERVICE_NAME = Regex("[A-Za-z0-9_-]{1,40}")

internal fun Application.installRequestTracing() {
    intercept(ApplicationCallPipeline.Setup) {
        val trace = call.startTrace()
        call.response.headers.append(TraceHeaders.TRACE_ID, trace.id)
        withContext(trace) {
            try {
                proceed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                handleFailure(call, e)
            }
        }
    }
}

internal fun ApplicationCall.isInternal(): Boolean {
    return request.path().startsWith(INTERNAL_PATH_PREFIX)
}

internal fun ApplicationCall.initiator(): String {
    if (isInternal()) return "internal:${callingService()}"
    return principal<AppPrincipal>()?.let { "user:${it.userId}" } ?: "anonymous"
}

private fun ApplicationCall.startTrace(): Trace {
    val step = "request:${Uuid.random().toHexString().take(STEP_ID_LENGTH)}"
    val callerTrace = if (isInternal()) Trace.parse(request.header(TraceHeaders.INTERNAL_TRACE)) else null
    return callerTrace?.next(step) ?: Trace.start(step)
}

private fun ApplicationCall.callingService(): String {
    return request.header(HttpHeaders.UserAgent)?.takeIf(SERVICE_NAME::matches) ?: "unknown"
}
