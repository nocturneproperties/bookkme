package com.bookk.cli.command.access

import com.bookk.cli.access.CheckAccess
import com.bookk.cli.command.base.BookkmeCommand
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class AccessCheckCommand(private val checkAccess: CheckAccess) : BookkmeCommand(
    name = "check",
    summary = "Show the name and level the server knows your SSH key by, without changing anything",
) {
    private val server by option("--server")
        .help("The server's address, needed only without a vault, the first time and when it changes")

    override fun run() {
        checkAccess(server)
    }
}
