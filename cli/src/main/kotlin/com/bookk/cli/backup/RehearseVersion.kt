package com.bookk.cli.backup

import com.bookk.cli.release.ServerReleases

internal class RehearseVersion(
    private val restoreScript: RestoreScript,
    private val serverReleases: ServerReleases,
) {

    operator fun invoke(version: String, until: String?): Int {
        return restoreScript.rehearse(until) { place ->
            serverReleases.requireSupported(version)
            serverReleases.unpack(version, place)
        }
    }
}
