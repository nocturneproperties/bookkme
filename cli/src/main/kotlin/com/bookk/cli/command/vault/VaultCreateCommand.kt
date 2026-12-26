package com.bookk.cli.command.vault

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.vault.CreateVault
import com.bookk.cli.vault.TakeOverVault
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import kotlin.io.path.Path

internal class VaultCreateCommand(
    private val createVault: CreateVault,
    private val takeOverVault: TakeOverVault,
) : BookkmeCommand(
    name = "create",
    summary = "Create the encrypted file with every production secret on this machine",
) {
    private val from by option("--from").help("Take over this existing vault instead of generating a new one")

    override fun run() {
        val existing = from
        if (existing == null) createVault() else takeOverVault(Path(existing))
    }
}
