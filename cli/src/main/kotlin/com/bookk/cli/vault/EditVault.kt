package com.bookk.cli.vault

import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs

internal class EditVault(
    private val build: CliBuild,
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val programs: Programs,
) {

    operator fun invoke(editor: String?): Int {
        build.requireRelease()
        operatorFolder.requireVault()

        return ansible.prepared { place ->
            programs.run(VaultPrograms.edit(operatorFolder.vault), place.withEditor(editor))
        }
    }

    private fun Place.withEditor(editor: String?): Place {
        return if (editor == null) this else copy(environment = environment + ("EDITOR" to editor))
    }
}
