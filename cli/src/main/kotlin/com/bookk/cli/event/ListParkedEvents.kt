package com.bookk.cli.event

import com.bookk.cli.system.Console

internal class ListParkedEvents(
    private val events: ParkedEvents,
    private val console: Console,
) {

    operator fun invoke() {
        events.requireReady(changes = false)

        val parked = events.list()
        if (parked.isEmpty()) return console.show("\n  No event is parked.")
        console.show("\n${describe(parked)}")
    }

    private fun describe(parked: List<ParkedTopic>): String {
        val serviceWidth = parked.maxOf { it.service.length }
        val topicWidth = parked.maxOf { it.topic.length }
        return parked.joinToString("\n") {
            "  ${it.service.padEnd(serviceWidth)}   ${it.topic.padEnd(topicWidth)}   ${it.description}"
        }
    }
}
