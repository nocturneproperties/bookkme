package com.bookk.cli.vault

import java.nio.file.Path

internal object VaultPrograms {
    fun importSecrets(python: String, vararg options: String): List<String> {
        return listOf(python, "scripts/import-secrets.py") + options
    }

    fun view(vault: Path): List<String> {
        return listOf("ansible-vault", "view", "$vault")
    }

    fun edit(vault: Path): List<String> {
        return listOf("ansible-vault", "edit", "$vault")
    }

    fun encryptInto(target: Path): List<String> {
        return listOf("ansible-vault", "encrypt", "--output", "$target")
    }
}
