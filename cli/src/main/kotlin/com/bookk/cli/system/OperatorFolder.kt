package com.bookk.cli.system

import com.bookk.cli.CommandRefused
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.exists

internal class OperatorFolder(home: Path) {
    private val folder: Path = home.resolve(".bookkme")
    val vault: Path = folder.resolve("vault.yml")

    fun requireVault() {
        if (!vault.exists()) {
            throw CommandRefused(
                "There is no vault at $vault. Create one with 'bookkme prod vault create', " +
                    "or take over an existing one with 'bookkme prod vault create --from <file>'.",
            )
        }
    }

    fun create() {
        if (!folder.exists()) Files.createDirectory(folder, OPERATOR_ONLY)
    }

    private companion object {
        val OPERATOR_ONLY = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
    }
}
