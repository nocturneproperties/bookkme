package com.bookk.cli.event

import com.bookk.cli.CommandRefused
import com.bookk.cli.access.OperationsServer

internal class ParkedEvents(private val server: OperationsServer) {

    fun requireReady(changes: Boolean) {
        if (changes) server.requireChangesAllowed()
        server.requireReady()
    }

    fun list(): List<ParkedTopic> {
        return server.send("events-list")["events"]?.split(",").orEmpty().map(ParkedTopic::of)
    }

    fun replay(parked: ParkedTopic, request: Int) {
        val fields = mapOf(
            "request" to "$request",
            "service" to parked.service,
            "topic" to parked.topic,
            "expected" to "${parked.waiting}",
        )
        val requested = server.send("events-replay", fields)["requested"]
        if (requested != "${parked.waiting}") {
            throw CommandRefused("The server didn't confirm the replay. Look at the events with 'events list'.")
        }
    }
}
