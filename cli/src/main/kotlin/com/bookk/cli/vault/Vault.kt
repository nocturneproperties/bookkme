package com.bookk.cli.vault

import java.nio.file.Path

internal interface Vault {
    fun create(existing: Path?)

    fun update()

    fun edit(editor: String?): Int

    fun view(): Int
}
