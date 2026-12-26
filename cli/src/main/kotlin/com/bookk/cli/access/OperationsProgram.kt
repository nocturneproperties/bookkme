package com.bookk.cli.access

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.release.InstallScript
import java.security.MessageDigest
import kotlin.io.path.readBytes

internal class OperationsProgram(
    private val build: CliBuild,
    private val deployment: EmbeddedDeployment,
) {

    fun requireInstalledOn(server: ServerSetup) {
        if (server.runs(program = digestOf(PROGRAM), procedures = digestOf(PROCEDURES))) return

        throw CommandRefused(
            when {
                server.release == NO_RELEASE -> updateEitherSide()
                build.isOlderThan(server.release) -> updateBookkme(server.release)
                else -> updateServer()
            },
        )
    }

    private fun digestOf(file: String): String {
        val content = deployment.unpacked { it.resolve(file).readBytes() }
        return MessageDigest.getInstance("SHA-256").digest(content).toHexString()
    }

    private fun updateEitherSide(): String {
        return "The server wasn't set up by a released bookkme, so either side can be older. Nothing was " +
            "changed. Update bookkme first:\n\n  ${InstallScript.NEWEST}\n\nIf you have the newest one, " +
            "someone with the infrastructure level has to run 'bookkme prod infra apply --tags ssh'."
    }

    private fun updateBookkme(serverRelease: String): String {
        return "The server was set up by bookkme $serverRelease, and this is ${build.version}. Nothing was " +
            "changed. Update bookkme with:\n\n  ${InstallScript.commandFor(serverRelease)}"
    }

    private fun updateServer(): String {
        return "The server was set up by another bookkme than this one, ${build.version}. Nothing was changed. " +
            "Someone with the infrastructure level has to run 'bookkme prod infra apply --tags ssh' with " +
            "bookkme ${build.version}."
    }

    companion object {
        const val PROGRAM = "ansible/roles/ssh_access/files/bookkme-operations.py"
        const val PROCEDURES = "ansible/roles/ssh_access/files/operations.sql"
        private const val NO_RELEASE = "0.0.0"
    }
}
