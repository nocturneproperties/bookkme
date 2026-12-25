package com.bookk.cli.vault

import java.nio.file.Path

internal interface Vault {
    fun create(existing: Path?)

    fun edit(editor: String?): Int
}
