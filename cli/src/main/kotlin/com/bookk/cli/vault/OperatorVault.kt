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

    override fun update() {
        build.requireRelease()
        operatorFolder.requireVault()

        val vault = operatorFolder.vault.toRealPath()
        writeVault(vault, ::updateInto) { updated ->
            console.requireConfirmation("Save the updated vault for PRODUCTION?")
            updated.moveTo(vault, StandardCopyOption.ATOMIC_MOVE)
        }
        console.show("Updated ${operatorFolder.vault}. Save a copy of it outside this machine.")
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

    override fun view(): Int {
        build.requireRelease()
        operatorFolder.requireVault()

        return ansible.prepared { place -> programs.run(viewing(operatorFolder.vault), place) }
    }

    private fun generate() {
        console.show(NEW_KEYS_WARNING)
        console.requireConfirmation("Generate a new vault for PRODUCTION in ${operatorFolder.vault}?")

        writeVault(operatorFolder.vault, ::generateInto) { it.moveTo(operatorFolder.vault) }
        console.show("Created ${operatorFolder.vault}. Fill in the values above with 'bookkme prod vault edit'.")
    }

    private fun takeOver(existing: Path) {
        if (!existing.isRegularFile()) throw CommandRefused("There is no vault file at $existing.")
        val original = existing.toRealPath()
        console.show("Found the vault $original. It moves to ${operatorFolder.vault}, and a link stays in its place.")
        console.requireConfirmation("Use this vault for PRODUCTION?")

        writeVault(operatorFolder.vault, { target, _ -> original.copyTo(target) }) { it.moveTo(operatorFolder.vault) }
        replaceWithLink(original)
        console.show("The vault is now ${operatorFolder.vault}.")
    }

    private fun generateInto(target: Path, place: Place) {
        val generate = listOf(ansible.python(), IMPORT_SECRETS)
        if (!programs.pipe(listOf(generate, encryptingInto(target)), place)) {
            throw CommandRefused("The vault was not created.")
        }
    }

    private fun updateInto(target: Path, place: Place) {
        val update = listOf(ansible.python(), IMPORT_SECRETS, "--update")
        if (!programs.pipe(listOf(viewing(operatorFolder.vault), update, encryptingInto(target)), place)) {
            throw CommandRefused("The vault was not updated.")
        }
    }

    private fun writeVault(vault: Path, write: (Path, Place) -> Unit, install: (Path) -> Unit) {
        operatorFolder.create()
        val unfinished = vault.resolveSibling("vault.yml.new")
        unfinished.deleteIfExists()
        try {
            ansible.prepared { place ->
                write(unfinished, place)
                requireReadable(unfinished, place)
            }
            unfinished.setPosixFilePermissions(PosixFilePermissions.fromString("rw-------"))
            install(unfinished)
        } finally {
            unfinished.deleteIfExists()
        }
    }

    private fun requireReadable(vault: Path, place: Place) {
        programs.read(viewing(vault), place)
            ?: throw CommandRefused("The vault password doesn't open this vault, so nothing was changed.")
    }

    private fun viewing(vault: Path): List<String> {
        return listOf("ansible-vault", "view", "$vault")
    }

    private fun encryptingInto(target: Path): List<String> {
        return listOf("ansible-vault", "encrypt", "--output", "$target")
    }

    private fun replaceWithLink(original: Path) {
        val link = original.resolveSibling("${original.fileName}.link")
        link.createSymbolicLinkPointingTo(operatorFolder.vault)
        link.moveTo(original, StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        const val IMPORT_SECRETS = "scripts/import-secrets.py"
        val NEW_KEYS_WARNING = """
            A new vault gets new keys and passwords, so it is only for a new installation.
            It can't open the data of an existing one. To use the vault you already have, answer no and run
            'bookkme prod vault create --from <file>'.
        """.trimIndent()
    }
}
