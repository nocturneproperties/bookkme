package com.bookk.cli.command.vault

import com.bookk.cli.vault.Vault
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand

internal class VaultUpdate(private val vault: Vault) : CoreCliktCommand(name = "update") {
    override fun help(context: Context): String {
        return "Add what this release needs to the vault, without replacing any value that is set"
    }

    override fun run() {
        vault.update()
    }
}
