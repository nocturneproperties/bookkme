package com.bookk.cli.command.vault

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.vault.UpdateVault

internal class VaultUpdateCommand(private val updateVault: UpdateVault) : BookkmeCommand(
    name = "update",
    summary = "Add what this release needs to the vault, without replacing any value that is set",
) {
    override fun run() {
        updateVault()
    }
}
