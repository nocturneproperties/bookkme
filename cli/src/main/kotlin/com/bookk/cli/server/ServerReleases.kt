package com.bookk.cli.server

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.createDirectory

internal class ServerReleases(private val build: CliBuild, private val programs: Programs) {

    fun requireSupported(version: String) {
        val minimum = readProperties(version).getProperty(MINIMUM_CLI_VERSION) ?: return

        if (build.isOlderThan(minimum)) {
            throw CommandRefused(
                "Server $version needs bookkme $minimum or newer, and this is ${build.version}. Nothing was changed. " +
                    "Install it with:\n\n  curl -fsSL $INSTALL_SCRIPT | bash -s -- $minimum",
            )
        }
    }

    fun unpack(version: String, place: Place): Path {
        val archive = place.folder.resolveSibling("server.tar.gz")
        val folder = place.folder.resolveSibling("server").createDirectory()

        val url = "https://codeload.github.com/$REPOSITORY/tar.gz/refs/tags/monolith/$version"
        requireFound(programs.read(DOWNLOAD + listOf("--output", "$archive", url), place), version)
        val unpacking = listOf("tar", "-xzf", "$archive", "-C", "$folder", "--strip-components", "1")
        if (programs.run(unpacking, place) != 0) throw CommandRefused("Can't unpack server $version from GitHub.")
        return folder
    }

    private fun readProperties(version: String): Properties {
        val url = "https://raw.githubusercontent.com/$REPOSITORY/refs/tags/monolith/$version/gradle.properties"
        val answer = programs.read(DOWNLOAD + url)
        requireFound(answer, version)

        return Properties().apply { load(answer?.substringBeforeLast("\n").orEmpty().reader()) }
    }

    private fun requireFound(answer: String?, version: String) {
        when (val status = answer?.substringAfterLast("\n")) {
            FOUND -> return
            NOT_FOUND -> throw CommandRefused("There is no server version $version, so nothing was changed.")
            null -> throw CommandRefused("Can't reach GitHub to read server $version, so nothing was changed.")
            else -> throw CommandRefused("GitHub answered $status for server $version, so nothing was changed.")
        }
    }

    private companion object {
        const val REPOSITORY = "nocturneproperties/bookkme"
        const val INSTALL_SCRIPT = "https://raw.githubusercontent.com/$REPOSITORY/main/cli/install.sh"
        const val MINIMUM_CLI_VERSION = "cli.minimumVersion"
        const val FOUND = "200"
        const val NOT_FOUND = "404"
        val DOWNLOAD = listOf("curl", "--disable", "--silent", "--show-error", "--location", "--proto", "=https") +
            listOf("--connect-timeout", "15", "--max-time", "120", "--write-out", "\\n%{http_code}")
    }
}
