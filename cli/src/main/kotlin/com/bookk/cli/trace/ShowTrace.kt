package com.bookk.cli.trace

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.Console

internal class ShowTrace(
    private val logs: TraceLogs,
    private val console: Console,
) {

    operator fun invoke(traceId: String) {
        val id = traceId.trim().lowercase()
        if (!TRACE_ID.matches(id)) {
            throw CommandRefused("'$traceId' isn't the id of a trace, which is 32 digits and letters from a to f.")
        }

        val log = logs.read(id)
        if (log.lines.isEmpty()) {
            throw CommandRefused("No log line has the trace $id. It may be mistyped, or its lines are already deleted.")
        }
        console.show(log.lines.joinToString("\n"))
        if (!log.isComplete) console.showError("The trace has more lines than these, the oldest ones.")
    }

    private companion object {
        val TRACE_ID = Regex("[0-9a-f]{32}")
    }
}
