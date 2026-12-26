package com.bookk.cli.vault

import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Programs

internal class ViewVault(
    private val build: CliBuild,
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val programs: Programs,
) {

    operator fun invoke(): Int {
        build.requireRelease()
        operatorFolder.requireVault()

        return ansible.prepared { place ->
            programs.run(VaultPrograms.view(operatorFolder.vault), place)
        }
    }
}
