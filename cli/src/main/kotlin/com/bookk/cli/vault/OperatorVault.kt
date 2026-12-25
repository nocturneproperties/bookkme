package com.bookk.cli.vault

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.copyTo
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.moveTo
import kotlin.io.path.setPosixFilePermissions

internal class OperatorVault(
    private val build: CliBuild,
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val programs: Programs,
    private val console: Console,
) : Vault {

    override fun create(existing: Path?) {
        build.requireRelease()
        if (operatorFolder.vault.exists(LinkOption.NOFOLLOW_LINKS)) {
            throw CommandRefused("There is already a vault at ${operatorFolder.vault}, and it is never replaced.")
        }

        if (existing == null) generate() else takeOver(existing)
    }

    override fun edit(editor: String?): Int {
        build.requireRelease()
        operatorFolder.requireVault()

        return ansible.prepared { place ->
            val chosenEditor = if (editor == null) emptyMap() else mapOf("EDITOR" to editor)
            val editing = place.copy(environment = place.environment + chosenEditor)
            programs.run(listOf("ansible-vault", "edit", "${operatorFolder.vault}"), editing)
        }
    }

    private fun generate() {
        console.show(NEW_KEYS_WARNING)
        requireConfirmation("Generate a new vault for PRODUCTION in ${operatorFolder.vault}?")

        saveVault { target, place ->
            val generate = listOf(ansible.python(), "scripts/import-secrets.py")
            val encrypt = listOf("ansible-vault", "encrypt", "--output", "$target")
            if (!programs.pipe(listOf(generate, encrypt), place)) throw CommandRefused("The vault was not created.")
        }
        console.show("Created ${operatorFolder.vault}. Fill in the values above with 'bookkme prod vault edit'.")
    }

    private fun takeOver(existing: Path) {
        if (!existing.isRegularFile()) throw CommandRefused("There is no vault file at $existing.")
        val original = existing.toRealPath()
        console.show("Found the vault $original. It moves to ${operatorFolder.vault}, and a link stays in its place.")
        requireConfirmation("Use this vault for PRODUCTION?")

        saveVault { target, _ -> original.copyTo(target) }
        replaceWithLink(original)
        console.show("The vault is now ${operatorFolder.vault}.")
    }

    private fun requireConfirmation(question: String) {
        if (!console.confirm(question)) throw CommandRefused("Nothing was changed.")
    }

    private fun saveVault(write: (Path, Place) -> Unit) {
        operatorFolder.create()
        val unfinished = operatorFolder.vault.resolveSibling("vault.yml.new")
        unfinished.deleteIfExists()
        try {
            ansible.prepared { place ->
                write(unfinished, place)
                requireReadable(unfinished, place)
            }
            unfinished.setPosixFilePermissions(PosixFilePermissions.fromString("rw-------"))
            unfinished.moveTo(operatorFolder.vault)
        } finally {
            unfinished.deleteIfExists()
        }
    }

    private fun requireReadable(vault: Path, place: Place) {
        programs.read(listOf("ansible-vault", "view", "$vault"), place)
            ?: throw CommandRefused("The vault password doesn't open this vault, so nothing was changed.")
    }

    private fun replaceWithLink(original: Path) {
        val link = original.resolveSibling("${original.fileName}.link")
        link.createSymbolicLinkPointingTo(operatorFolder.vault)
        link.moveTo(original, StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        val NEW_KEYS_WARNING = """
            A new vault gets new keys and passwords, so it is only for a new installation.
            It can't open the data of an existing one. To use the vault you already have, answer no and run
            'bookkme prod vault create --from <file>'.
        """.trimIndent()
    }
}
