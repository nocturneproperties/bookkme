package com.bookk.cli.command.event

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.event.ListParkedEvents

internal class EventsListCommand(private val listParkedEvents: ListParkedEvents) : BookkmeCommand(
    name = "list",
    summary = "Show how many events are parked, by service and topic",
) {
    override fun run() {
        listParkedEvents()
    }
}
