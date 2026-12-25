package com.bookk.cli.command

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand

internal class CommandGroup(name: String, private val summary: String) : CoreCliktCommand(name) {
    override fun help(context: Context): String {
        return summary
    }

    override fun run() {
    }
}
