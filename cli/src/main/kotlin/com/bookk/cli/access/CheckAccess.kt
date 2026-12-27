package com.bookk.cli.access

import com.bookk.cli.system.Console

internal class CheckAccess(
    private val login: OperationsLogin,
    private val program: OperationsProgram,
    private val databaseServer: DatabaseServer,
    private val console: Console,
) {

    operator fun invoke(server: String?) {
        val address = server ?: databaseServer.requireAddress()
        val setup = login.readSetup(address)

        if (setup.hasDatabase) databaseServer.remember(address)
        program.requireInstalledOn(setup)
        console.show("The server knows you as ${setup.operator}, with the ${setup.level} level.")
        if (!setup.hasDatabase) console.show(ServerSetup.NO_DATABASE)
    }
}
