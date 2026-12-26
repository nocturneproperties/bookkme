package com.bookk.cli.event

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class ReplayParkedEvents(
    private val environment: Environment,
    private val events: ParkedEvents,
    private val questions: OperatorQuestions,
    private val console: Console,
) {

    operator fun invoke(service: String, topic: String, request: Int?, onlyCheck: Boolean) {
        events.requireReady(changes = !onlyCheck)
        val parked = requireWaiting(service, topic)

        console.show("\n  Found      ${parked.service} · ${parked.topic} · ${parked.description}")
        console.show("  Will do    replay ${eventsText(parked.waiting)} on ${environment.title}, within a minute\n")
        if (!onlyCheck) replay(parked, questions.requestNumber(request))
    }

    private fun requireWaiting(service: String, topic: String): ParkedTopic {
        val parked = events.list().find { it.service == service && it.topic == topic }
            ?: throw CommandRefused(
                "No $topic event of $service is parked. Nothing was changed. See which are with 'events list'.",
            )
        if (parked.waiting == 0) {
            throw CommandRefused("The replay is already requested. The server does it within a minute.")
        }
        return parked
    }

    private fun eventsText(count: Int): String {
        return if (count == 1) "1 event" else "$count events"
    }

    private fun replay(parked: ParkedTopic, number: Int) {
        val replayed = eventsText(parked.waiting)
        console.requireConfirmation("Replay $replayed on ${environment.title}?")
        events.replay(parked, number)
        console.show("✓ The replay of $replayed is requested · recorded under request $number")
        console.show("  Run 'events list' in two minutes. An event it still shows failed again or can't be replayed.")
    }
}
