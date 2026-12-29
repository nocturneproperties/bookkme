package com.bookk.cli.command.trace

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.trace.ShowTrace
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help

internal class TraceCommand(private val showTrace: ShowTrace) : BookkmeCommand(
    name = "trace",
    summary = "Show every log line of one request or job, oldest first",
) {
    private val id by argument().help("The id: X-Trace-Id in the response, or trace= in a log line")

    override fun run() {
        showTrace(id)
    }
}
