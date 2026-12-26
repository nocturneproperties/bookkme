package com.bookk.cli.backup

import java.nio.file.Path

internal interface Backups {
    fun drill(until: String?): Int

    fun rehearseVersion(version: String, until: String?): Int

    fun rehearseCheckout(checkout: Path, until: String?): Int
}
