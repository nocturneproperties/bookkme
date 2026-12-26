package com.bookk.cli.dev

import com.bookk.cli.system.Console

internal class StopStack(private val containers: DevContainers, private val console: Console) {

    operator fun invoke() {
        val found = containers.list()
        if (found.isEmpty()) return console.show("The dev stack isn't running, so there is nothing to stop.")

        console.show("Stopping ${found.joinToString { it.service }}…")
        containers.remove(found)
        console.show("✓ The dev stack is stopped. Its data is kept for the next rollout.")
    }
}
