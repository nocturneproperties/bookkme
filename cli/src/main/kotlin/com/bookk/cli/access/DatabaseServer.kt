package com.bookk.cli.access

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Programs

internal class DatabaseServer(
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val programs: Programs,
) {

    fun requireAddress(): String {
        return if (operatorFolder.hasVault()) readFromVault() else operatorFolder.requireServer()
    }

    fun remember(address: String) {
        if (!operatorFolder.hasVault()) operatorFolder.saveServer(address)
    }

    private fun readFromVault(): String {
        val address = ansible.preparedWithOperatorFiles { place ->
            programs.read(listOf("bash", "scripts/database-server.sh"), place)
        }
        return address?.trim() ?: throw CommandRefused(
            "The server's address can't be read from the vault at ${operatorFolder.vault}, so nothing was sent to it.",
        )
    }
}
