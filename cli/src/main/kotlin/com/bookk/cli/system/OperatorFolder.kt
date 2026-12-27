package com.bookk.cli.system

import com.bookk.cli.CommandRefused
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class OperatorFolder(home: Path) {
    private val folder: Path = home.resolve(".bookkme")
    val vault: Path = folder.resolve("vault.yml")
    private val server: Path = folder.resolve("server")
    private val phone: Path = folder.resolve("phone")

    fun hasVault(): Boolean {
        return vault.exists()
    }

    fun requireVault() {
        if (!hasVault()) {
            throw CommandRefused(
                "There is no vault at $vault. Create one with 'bookkme prod vault create', " +
                    "or take over an existing one with 'bookkme prod vault create --from <file>'.",
            )
        }
    }

    fun requireNoVault() {
        if (vault.exists(LinkOption.NOFOLLOW_LINKS)) {
            throw CommandRefused("There is already a vault at $vault, and it is never replaced.")
        }
    }

    fun requireServer(): String {
        return readServer() ?: throw CommandRefused(
            "bookkme doesn't know the server yet, and there is no vault to read its address from. " +
                "Name it once, and it is remembered: " +
                "'bookkme prod access check --server <address>'.",
        )
    }

    fun readServer(): String? {
        return if (server.exists()) server.readText().trim() else null
    }

    fun saveServer(address: String) {
        create()
        server.writeText("$address\n")
    }

    fun requirePhone(): String {
        if (!phone.exists()) {
            throw CommandRefused(
                "bookkme doesn't know your phone's address yet. Name it once, and it is remembered: " +
                    "'bookkme dev proxy --phone <address>'.",
            )
        }
        return phone.readText().trim()
    }

    fun savePhone(address: String) {
        create()
        phone.writeText("$address\n")
    }

    fun linkInto(ansibleFolder: Path) {
        ansibleFolder.resolve(VAULT_LINK).createSymbolicLinkPointingTo(vault)
        KEPT_FOLDERS.forEach { name ->
            val kept = folder.resolve(name)
            create(kept)
            ansibleFolder.resolve(name).createSymbolicLinkPointingTo(kept)
        }
    }

    fun create() {
        create(folder)
    }

    private fun create(directory: Path) {
        if (!directory.exists()) Files.createDirectory(directory, OPERATOR_ONLY)
    }

    private companion object {
        const val VAULT_LINK = "inventory/group_vars/all/vault.yml"
        val KEPT_FOLDERS = listOf("backups", "vpn-clients")
        val OPERATOR_ONLY = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
    }
}
