package com.bookk.cli.command.flag

import com.bookk.cli.command.base.CommandGroup
import com.bookk.cli.flag.FlagOperations
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun flagCommands(flags: FlagOperations): CoreCliktCommand {
    return CommandGroup(name = "flag", summary = "Features that can be turned on and off while the server runs")
        .subcommands(FlagListCommand(flags.list), FlagSetCommand(flags.set))
}
