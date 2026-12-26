package com.bookk.cli.vault

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.deleteIfExists
import kotlin.io.path.moveTo
import kotlin.io.path.setPosixFilePermissions

internal class VaultWriter(
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val programs: Programs,
) {

    fun create(write: (Path, Place) -> Unit) {
        val vault = operatorFolder.vault
        writeBeside(vault, write) { written -> written.moveTo(vault) }
    }

    fun replace(write: (Path, Place) -> Unit, confirm: () -> Unit) {
        val vault = operatorFolder.vault.toRealPath()
        writeBeside(vault, write) { written ->
            confirm()
            written.moveTo(vault, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    private fun writeBeside(vault: Path, write: (Path, Place) -> Unit, install: (Path) -> Unit) {
        operatorFolder.create()
        val unfinished = vault.resolveSibling("vault.yml.new")
        unfinished.deleteIfExists()
        try {
            ansible.prepared { place ->
                write(unfinished, place)
                requireReadable(unfinished, place)
            }
            unfinished.setPosixFilePermissions(OPERATOR_ONLY)
            install(unfinished)
        } finally {
            unfinished.deleteIfExists()
        }
    }

    private fun requireReadable(vault: Path, place: Place) {
        programs.read(VaultPrograms.view(vault), place)
            ?: throw CommandRefused("The vault password doesn't open this vault, so nothing was changed.")
    }

    private companion object {
        val OPERATOR_ONLY = PosixFilePermissions.fromString("rw-------")
    }
}
