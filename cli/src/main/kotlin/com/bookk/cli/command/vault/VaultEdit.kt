package com.bookk.cli.command.vault

import com.bookk.cli.vault.Vault
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.context
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.arguments.multiple

internal class VaultEdit(private val vault: Vault) : CoreCliktCommand(name = "edit") {
    private val editor by argument()
        .help("The editor to use instead of \$EDITOR, such as nano or code --wait")
        .multiple()

    init {
        context { allowInterspersedArgs = false }
    }

    override fun help(context: Context): String {
        return "Open the vault in your editor and encrypt it again when you save"
    }

    override fun run() {
        val exitCode = vault.edit(editor.joinToString(" ").ifEmpty { null })
        if (exitCode != 0) throw ProgramResult(exitCode)
    }
}
