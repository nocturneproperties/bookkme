package com.bookk.cli.trace

import com.bookk.cli.access.OperationsServer

internal class ServerTraceLogs(private val server: OperationsServer) : TraceLogs {

    override fun read(traceId: String): TraceLog {
        server.requireReady()

        val answer = server.send("trace-logs", mapOf("trace" to traceId))
        val lines = answer.filterKeys { it.toIntOrNull() != null }.values.toList()
        return TraceLog(lines, isComplete = answer["complete"] == "yes")
    }
}
