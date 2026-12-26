package com.bookk.cli.vault

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.Path

internal class UpdateVault(
    private val build: CliBuild,
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val writer: VaultWriter,
    private val programs: Programs,
    private val console: Console,
) {

    operator fun invoke() {
        build.requireRelease()
        operatorFolder.requireVault()

        writer.replace(::updateInto) {
            console.requireConfirmation("Save the updated vault for PRODUCTION?")
        }
        console.show("Updated ${operatorFolder.vault}. Save a copy of it outside this machine.")
    }

    private fun updateInto(target: Path, place: Place) {
        val view = VaultPrograms.view(operatorFolder.vault)
        val update = VaultPrograms.importSecrets(ansible.python(), "--update")
        val encrypt = VaultPrograms.encryptInto(target)
        if (!programs.pipe(listOf(view, update, encrypt), place)) throw CommandRefused("The vault was not updated.")
    }
}
