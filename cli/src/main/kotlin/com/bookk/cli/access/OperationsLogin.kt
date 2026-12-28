package com.bookk.cli.access

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs

internal class OperationsLogin(
    private val build: CliBuild,
    private val program: OperationsProgram,
    private val databaseServer: DatabaseServer,
    private val programs: Programs,
    private val place: Place,
) : OperationsServer {

    private var readyAddress: String? = null

    override fun requireReady() {
        val address = databaseServer.requireAddress()
        val setup = readSetup(address)
        program.requireInstalledOn(setup)
        if (!setup.hasDatabase) throw CommandRefused(ServerSetup.NO_DATABASE)

        readyAddress = address
    }

    override fun requireChangesAllowed() {
        build.requireRelease()
    }

    override fun send(request: String, fields: Map<String, String>): Map<String, String> {
        val address = readyAddress ?: databaseServer.requireAddress()
        val answer = programs.send(SSH + listOf(address, request), ServerProtocol.inputOf(fields), place)
            ?: throw CommandRefused("The server $address gave no answer. Check what changed before trying again.")
        return ServerProtocol.answerOf(answer)
    }

    fun readSetup(address: String): ServerSetup {
        if (!ADDRESS.matches(address)) throw CommandRefused("'$address' isn't the address of a server.")

        val answer = programs.read(SSH + listOf(address, "access"), place) ?: throw CommandRefused(
            "The server $address can't be reached or doesn't accept your SSH key. Someone with the " +
                "infrastructure level can check whether your key is on the list.",
        )
        return ServerSetup.of(answer)
            ?: throw CommandRefused("The server $address didn't answer as a BookkMe server.")
    }

    private companion object {
        val ADDRESS = Regex("""[A-Za-z0-9][A-Za-z0-9.:-]*""")
        val SSH = listOf("ssh", "-T", "-o", "ClearAllForwardings=yes", "-o", "ConnectTimeout=15", "-l", "operations")
    }
}
