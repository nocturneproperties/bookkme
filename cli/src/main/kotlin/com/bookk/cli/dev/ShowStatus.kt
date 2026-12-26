package com.bookk.cli.dev

import com.bookk.cli.system.Console

internal class ShowStatus(
    private val containers: DevContainers,
    private val machine: DevMachine,
    private val phoneRoute: PhoneRoute,
    private val console: Console,
) {

    operator fun invoke() {
        val found = containers.list()

        console.show(stackOf(found))
        console.show("\n  ${addressOfTheMachine()}\n")
        console.show(phoneRoute.check().joinToString("\n", transform = ::lineOf))
    }

    private fun stackOf(found: List<DevContainer>): String {
        if (found.isEmpty()) return "\n  The dev stack isn't running. Start it with 'bookkme dev rollout'."
        return found.joinToString("\n", prefix = "\n") { "  ${it.service.padEnd(WIDTH)}${it.status}" }
    }

    private fun addressOfTheMachine(): String {
        val addresses = machine.addresses()
        if (addresses.isEmpty()) return "${DevMachine.NO_NETWORK}, so a phone can't reach it."
        return "The phone and the debug build point to ${addresses.joinToString(" or ")}."
    }

    private fun lineOf(part: RoutePart): String {
        val mark = if (part.works) "✓" else "✗"
        return "  $mark ${part.title.padEnd(WIDTH)}${part.details}"
    }

    private companion object {
        const val WIDTH = 24
    }
}
