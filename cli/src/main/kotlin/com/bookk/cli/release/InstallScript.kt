package com.bookk.cli.release

internal object InstallScript {
    private const val URL = "https://raw.githubusercontent.com/nocturneproperties/bookkme/main/cli/install.sh"

    const val NEWEST = "curl -fsSL $URL | bash"

    fun commandFor(version: String): String {
        return "$NEWEST -s -- $version"
    }
}
