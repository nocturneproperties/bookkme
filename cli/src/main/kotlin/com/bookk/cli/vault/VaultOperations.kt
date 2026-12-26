package com.bookk.cli.vault

import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Programs

internal class VaultOperations(
    build: CliBuild,
    operatorFolder: OperatorFolder,
    ansible: Ansible,
    programs: Programs,
    console: Console,
) {
    private val writer = VaultWriter(operatorFolder, ansible, programs)

    val create = CreateVault(build, operatorFolder, ansible, writer, programs, console)
    val takeOver = TakeOverVault(build, operatorFolder, writer, console)
    val update = UpdateVault(build, operatorFolder, ansible, writer, programs, console)
    val edit = EditVault(build, operatorFolder, ansible, programs)
    val view = ViewVault(build, operatorFolder, ansible, programs)
}
