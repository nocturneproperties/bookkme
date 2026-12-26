package com.bookk.cli.command.legal

import com.bookk.cli.command.base.CommandGroup
import com.bookk.cli.legal.LegalOperations
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun legalCommands(legal: LegalOperations): CoreCliktCommand {
    return CommandGroup(name = "legal", summary = "The privacy policy, the terms and the data processing agreement")
        .subcommands(LegalPublishCommand(legal.publish), LegalAnnounceCommand(legal.announce))
}
