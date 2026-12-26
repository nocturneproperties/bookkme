package com.bookk.cli.command.base

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand

internal abstract class BookkmeCommand(name: String, private val summary: String) : CoreCliktCommand(name) {
    override fun help(context: Context): String {
        return summary
    }
}
