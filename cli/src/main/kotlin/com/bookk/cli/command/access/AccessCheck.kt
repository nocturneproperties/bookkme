package com.bookk.cli.command.access

import com.bookk.cli.access.ServerAccess
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class AccessCheck(private val access: ServerAccess) : CoreCliktCommand(name = "check") {
    private val server by option("--server")
        .help("The server's address, needed only the first time and when it changes")

    override fun help(context: Context): String {
        return "Show the name and level the server knows your SSH key by, without changing anything"
    }

    override fun run() {
        access.check(server)
    }
}
