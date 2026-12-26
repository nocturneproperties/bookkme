package com.bookk.cli.flag

import com.bookk.cli.system.Console

internal class ListFlags(
    private val flags: FeatureFlags,
    private val console: Console,
) {

    operator fun invoke() {
        flags.requireReady(changes = false)

        val known = flags.list()
        if (known.isEmpty()) return console.show("\n  The server has no feature flags.")
        console.show("\n${describe(known)}")
    }

    private fun describe(known: List<FeatureFlag>): String {
        val nameWidth = known.maxOf { it.name.length }
        return known.joinToString("\n") { flag ->
            "  ${flag.name.padEnd(nameWidth)}   ${flag.description}"
        }
    }
}
