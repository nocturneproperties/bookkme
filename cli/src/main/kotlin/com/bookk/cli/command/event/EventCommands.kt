package com.bookk.cli.command.event

import com.bookk.cli.command.base.CommandGroup
import com.bookk.cli.event.EventOperations
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun eventCommands(events: EventOperations): CoreCliktCommand {
    return CommandGroup(name = "events", summary = "Events that failed every attempt and wait for a replay")
        .subcommands(EventsListCommand(events.list), EventsReplayCommand(events.replay))
}
