package com.bookk.cli.command

import com.bookk.cli.command.infra.InfraApply
import com.bookk.cli.command.infra.InfraBootstrap
import com.bookk.cli.command.infra.InfraCheck
import com.bookk.cli.command.vault.VaultCreate
import com.bookk.cli.command.vault.VaultEdit
import com.bookk.cli.command.vault.VaultUpdate
import com.bookk.cli.command.vault.VaultView
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun commandsOf(environment: Environment, operations: Operations): CoreCliktCommand {
    val root = CommandGroup(name = "bookkme ${environment.word}", summary = "Commands for ${environment.title}")
    return when (environment) {
        Environment.PROD -> root.subcommands(infra(operations), vault(operations))
        Environment.DEV -> root
    }
}

private fun infra(operations: Operations): CoreCliktCommand {
    return CommandGroup(name = "infra", summary = "The servers and the stacks around the app").subcommands(
        InfraCheck(operations.playbooks),
        InfraApply(operations.playbooks),
        InfraBootstrap(operations.playbooks),
    )
}

private fun vault(operations: Operations): CoreCliktCommand {
    return CommandGroup(name = "vault", summary = "The encrypted file with every production secret").subcommands(
        VaultCreate(operations.vault),
        VaultUpdate(operations.vault),
        VaultEdit(operations.vault),
        VaultView(operations.vault),
    )
}
