package com.bookk.cli.command.vault

import com.bookk.cli.vault.Vault
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import kotlin.io.path.Path

internal class VaultCreate(private val vault: Vault) : CoreCliktCommand(name = "create") {
    private val from by option("--from").help("Take over this existing vault instead of generating a new one")

    override fun help(context: Context): String {
        return "Create the encrypted file with every production secret on this machine"
    }

    override fun run() {
        vault.create(from?.let(::Path))
    }
}
