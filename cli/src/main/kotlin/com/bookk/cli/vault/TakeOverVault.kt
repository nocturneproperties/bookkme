package com.bookk.cli.vault

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder
import java.nio.file.Path
import kotlin.io.path.copyTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.deleteIfExists
import kotlin.io.path.isRegularFile

internal class TakeOverVault(
    private val build: CliBuild,
    private val operatorFolder: OperatorFolder,
    private val writer: VaultWriter,
    private val console: Console,
) {

    operator fun invoke(existing: Path) {
        build.requireRelease()
        operatorFolder.requireNoVault()
        if (!existing.isRegularFile()) throw CommandRefused("There is no vault file at $existing.")

        val original = existing.toRealPath()
        console.show("Found the vault $original. It moves to ${operatorFolder.vault}.")
        console.requireConfirmation("Use this vault for PRODUCTION?")
        writer.create { target, _ -> original.copyTo(target) }
        original.deleteExisting()
        existing.deleteIfExists()
        console.show("The vault is now ${operatorFolder.vault}.")
    }
}
