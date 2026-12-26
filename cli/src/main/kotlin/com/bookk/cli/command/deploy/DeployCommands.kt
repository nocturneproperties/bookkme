package com.bookk.cli.command.deploy

import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.command.base.CommandGroup
import com.bookk.cli.release.ServerReleases
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun deployCommands(playbooks: Playbooks, serverReleases: ServerReleases): CoreCliktCommand {
    return CommandGroup(name = "deploy", summary = "The versions production runs").subcommands(
        DeployServerCommand(playbooks, serverReleases),
        DeployFrontendCommand(name = "site", title = "website", playbooks),
        DeployFrontendCommand(name = "webapp", title = "web app", playbooks),
    )
}
