package com.bookk.cli.command.access

import com.bookk.cli.access.CheckAccess
import com.bookk.cli.command.base.CommandGroup
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun accessCommands(checkAccess: CheckAccess): CoreCliktCommand {
    return CommandGroup(name = "access", summary = "Your SSH access to the servers").subcommands(
        AccessCheckCommand(checkAccess),
    )
}
