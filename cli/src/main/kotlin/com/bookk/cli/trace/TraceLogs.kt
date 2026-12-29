package com.bookk.cli.trace

internal interface TraceLogs {
    fun read(traceId: String): TraceLog
}
