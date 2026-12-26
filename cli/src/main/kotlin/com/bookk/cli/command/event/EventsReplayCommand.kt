package com.bookk.cli.command.event

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.bookk.cli.event.ReplayParkedEvents
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class EventsReplayCommand(private val replayParkedEvents: ReplayParkedEvents) : BookkmeCommand(
    name = "replay",
    summary = "Have a service handle its parked events of one topic again",
) {
    private val service by argument().help("The service, as 'events list' shows it")
    private val topic by argument().help("The topic, as 'events list' shows it")
    private val request by requestOption()
    private val check by option("--check").flag().help("Only show what would be replayed")

    override fun run() {
        replayParkedEvents(service, topic, request, onlyCheck = check)
    }
}
