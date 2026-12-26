package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.ExitCode
import com.bookk.cli.system.Console
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.parse

internal class CommandRunner(
    private val operations: Operations,
    private val console: Console,
) {

    fun needsNoEnvironment(command: List<String>): Boolean {
        return commandsWithoutEnvironment(operations).registeredSubcommandNames().contains(command.firstOrNull())
    }

    fun runWithoutEnvironment(command: List<String>): Int {
        return run(commandsWithoutEnvironment(operations), command)
    }

    fun run(environment: Environment, command: List<String>): Int {
        val name = command.first()
        val onlyEnvironment = onlyEnvironmentWith(name)
        if (onlyEnvironment != null && onlyEnvironment != environment) return refuseOutside(onlyEnvironment, name)

        return run(commandsOf(environment, operations), command)
    }

    private fun onlyEnvironmentWith(name: String): Environment? {
        return Environment.entries.find { environment ->
            commandsOnlyFor(environment, operations).any { it.commandName == name }
        }
    }

    private fun refuseOutside(environment: Environment, name: String): Int {
        console.showError("$name exists only for ${environment.word}")
        return ExitCode.WRONG_USAGE
    }

    private fun run(root: CoreCliktCommand, command: List<String>): Int {
        return try {
            root.parse(command)
            ExitCode.SUCCESS
        } catch (e: CliktError) {
            showResult(root, e)
            e.statusCode
        }
    }

    private fun showResult(root: CoreCliktCommand, result: CliktError) {
        val message = root.getFormattedHelp(result) ?: return
        if (result.printError) console.showError(message) else console.show(message)
    }
}
