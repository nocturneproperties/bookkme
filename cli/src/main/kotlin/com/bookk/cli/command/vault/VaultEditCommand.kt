package com.bookk.cli.command.vault

import com.bookk.cli.command.base.ProgramCommand
import com.bookk.cli.vault.EditVault
import com.github.ajalt.clikt.core.context
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.arguments.multiple

internal class VaultEditCommand(private val editVault: EditVault) : ProgramCommand(
    name = "edit",
    summary = "Open the vault in your editor and encrypt it again when you save",
) {
    private val editor by argument()
        .help("The editor to use instead of \$EDITOR, such as nano or code --wait")
        .multiple()

    init {
        context { allowInterspersedArgs = false }
    }

    override fun runProgram(): Int {
        return editVault(editor.joinToString(" ").ifEmpty { null })
    }
}
