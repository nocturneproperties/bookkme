package com.bookk.cli.access

import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder

internal class CheckAccess(
    private val login: OperationsLogin,
    private val program: OperationsProgram,
    private val operatorFolder: OperatorFolder,
    private val console: Console,
) {

    operator fun invoke(server: String?) {
        val address = server ?: operatorFolder.requireServer()
        val setup = login.readSetup(address)

        if (setup.hasDatabase) operatorFolder.saveServer(address)
        program.requireInstalledOn(setup)
        console.show("The server knows you as ${setup.operator}, with the ${setup.level} level.")
        if (!setup.hasDatabase) console.show(ServerSetup.NO_DATABASE)
    }
}
