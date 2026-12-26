package com.bookk.cli.vault

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.copyTo
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.isRegularFile
import kotlin.io.path.moveTo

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
        console.show("Found the vault $original. It moves to ${operatorFolder.vault}, and a link stays in its place.")
        console.requireConfirmation("Use this vault for PRODUCTION?")
        writer.create { target, _ -> original.copyTo(target) }
        replaceWithLink(original)
        console.show("The vault is now ${operatorFolder.vault}.")
    }

    private fun replaceWithLink(original: Path) {
        val link = original.resolveSibling("${original.fileName}.link")
        link.createSymbolicLinkPointingTo(operatorFolder.vault)
        link.moveTo(original, StandardCopyOption.ATOMIC_MOVE)
    }
}
