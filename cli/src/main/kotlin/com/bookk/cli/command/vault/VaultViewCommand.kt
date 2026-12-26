package com.bookk.cli.command.vault

import com.bookk.cli.command.base.ProgramCommand
import com.bookk.cli.vault.ViewVault

internal class VaultViewCommand(private val viewVault: ViewVault) : ProgramCommand(
    name = "view",
    summary = "Show the decrypted vault in this terminal",
) {
    override fun runProgram(): Int {
        return viewVault()
    }
}
