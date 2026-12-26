package com.bookk.cli.command.vault

import com.bookk.cli.command.base.CommandGroup
import com.bookk.cli.vault.VaultOperations
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun vaultCommands(vault: VaultOperations): CoreCliktCommand {
    return CommandGroup(name = "vault", summary = "The encrypted file with every production secret").subcommands(
        VaultCreateCommand(vault.create, vault.takeOver),
        VaultUpdateCommand(vault.update),
        VaultEditCommand(vault.edit),
        VaultViewCommand(vault.view),
    )
}
