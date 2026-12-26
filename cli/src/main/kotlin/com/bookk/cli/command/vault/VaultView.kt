package com.bookk.cli.command.vault

import com.bookk.cli.command.ProgramCommand
import com.bookk.cli.vault.Vault

internal class VaultView(private val vault: Vault) : ProgramCommand(
    name = "view",
    summary = "Show the decrypted vault in this terminal",
) {
    override fun runProgram(): Int {
        return vault.view()
    }
}
