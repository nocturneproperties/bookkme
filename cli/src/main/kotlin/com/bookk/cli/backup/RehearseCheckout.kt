package com.bookk.cli.backup

import java.nio.file.Path

internal class RehearseCheckout(private val restoreScript: RestoreScript) {

    operator fun invoke(checkout: Path, until: String?): Int {
        return restoreScript.rehearse(until) { checkout }
    }
}
