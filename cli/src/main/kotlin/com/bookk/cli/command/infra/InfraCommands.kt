package com.bookk.cli.command.infra

import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.command.base.CommandGroup
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun infraCommands(playbooks: Playbooks): CoreCliktCommand {
    return CommandGroup(name = "infra", summary = "The servers and the stacks around the app").subcommands(
        InfraCheckCommand(playbooks),
        InfraApplyCommand(playbooks),
        InfraBootstrapCommand(playbooks),
    )
}
