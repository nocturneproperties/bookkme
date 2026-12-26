package com.bookk.cli.vault

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.Path

internal class CreateVault(
    private val build: CliBuild,
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val writer: VaultWriter,
    private val programs: Programs,
    private val console: Console,
) {

    operator fun invoke() {
        build.requireRelease()
        operatorFolder.requireNoVault()

        console.show(NEW_KEYS_WARNING)
        console.requireConfirmation("Generate a new vault for PRODUCTION in ${operatorFolder.vault}?")
        writer.create(::generateInto)
        console.show("Created ${operatorFolder.vault}. Fill in the values above with 'bookkme prod vault edit'.")
    }

    private fun generateInto(target: Path, place: Place) {
        val generate = VaultPrograms.importSecrets(ansible.python())
        val encrypt = VaultPrograms.encryptInto(target)
        if (!programs.pipe(listOf(generate, encrypt), place)) throw CommandRefused("The vault was not created.")
    }

    private companion object {
        val NEW_KEYS_WARNING = """
            A new vault gets new keys and passwords, so it is only for a new installation.
            It can't open the data of an existing one. To use the vault you already have, answer no and run
            'bookkme prod vault create --from <file>'.
        """.trimIndent()
    }
}
