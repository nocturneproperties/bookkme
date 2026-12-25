package com.bookk.cli.command

import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.command.infra.InfraCheck
import com.bookk.cli.command.vault.VaultCreate
import com.bookk.cli.command.vault.VaultEdit
import com.bookk.cli.vault.Vault
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun commandsOf(environment: Environment, operations: Operations): CoreCliktCommand {
    val root = CommandGroup(name = "bookkme ${environment.word}", summary = "Commands for ${environment.title}")
    return when (environment) {
        Environment.PROD -> root.subcommands(infra(operations.playbooks), vault(operations.vault))
        Environment.DEV -> root
    }
}

private fun infra(playbooks: Playbooks): CoreCliktCommand {
    return CommandGroup(name = "infra", summary = "The servers and the stacks around the app")
        .subcommands(InfraCheck(playbooks))
}

private fun vault(vault: Vault): CoreCliktCommand {
    return CommandGroup(name = "vault", summary = "The encrypted file with every production secret")
        .subcommands(VaultCreate(vault), VaultEdit(vault))
}
