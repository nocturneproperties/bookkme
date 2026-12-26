package com.bookk.cli.command

import com.bookk.cli.command.base.ProgramCommand
import com.bookk.cli.release.UpdateCli
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.arguments.optional

internal class UpdateCommand(
    private val updateCli: UpdateCli,
) : ProgramCommand(name = "update", summary = "Install the newest bookkme on this machine, or the given version") {
    private val version by argument()
        .help("The version to install, such as 0.1.0, also to go back to it")
        .optional()

    override fun runProgram(): Int {
        return updateCli(version)
    }
}
