package com.bookk.cli.command

import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.parse
import com.github.ajalt.clikt.parsers.CommandLineParser

internal class BookkmeCli(
    private val build: CliBuild,
    private val console: Console,
    private val operations: Operations,
) {

    fun run(args: List<String>): Int {
        if (args == listOf("--version")) return showVersion()
        val environment = Environment.of(args.firstOrNull()) ?: return refuseWithoutEnvironment(args)

        val command = args.drop(1)
        return if (command.isEmpty()) openMenu(environment) else execute(environment, command)
    }

    private fun showVersion(): Int {
        console.show(build.toString())
        return 0
    }

    private fun refuseWithoutEnvironment(args: List<String>): Int {
        val fullCommands = Environment.entries.joinToString("\n") { environment ->
            (listOf("  bookkme", environment.word) + args).joinToString(" ")
        }
        console.showError("Nothing was done. Say which environment you mean:\n\n$fullCommands")
        return WRONG_USAGE
    }

    private fun openMenu(environment: Environment): Int {
        console.show("\n  BookkMe · ${environment.title} · $build\n\n${menuOf(environment)}\n")
        while (true) {
            val answer = console.ask("> ")?.trim() ?: return 0
            if (answer in LEAVE) return 0
            if (answer.isNotEmpty()) executeTyped(environment, answer)
        }
    }

    private fun executeTyped(environment: Environment, answer: String) {
        val command = try {
            CommandLineParser.tokenize(answer)
        } catch (e: CliktError) {
            console.showError(e.message ?: "Can't read '$answer'")
            return
        }
        if (command.isNotEmpty()) execute(environment, command)
    }

    private fun menuOf(environment: Environment): String {
        val groups = commandsOf(environment, operations).registeredSubcommands()
        if (groups.isEmpty()) return "  There are no commands for ${environment.word} yet. Leave with 'exit'."

        val lines = groups.map { group ->
            val commands = group.registeredSubcommands().joinToString(" · ") { it.commandName }
            "  ${group.commandName.replaceFirstChar(Char::uppercase).padEnd(GROUP_WIDTH)}$commands"
        }
        return (lines + "\n  Type a command, such as 'infra check --tags nginx', or 'exit'.").joinToString("\n")
    }

    private fun execute(environment: Environment, command: List<String>): Int {
        if (environment != Environment.PROD && command.first() in prodOnlyGroups()) {
            console.showError("${command.first()} exists only for prod")
            return WRONG_USAGE
        }

        val root = commandsOf(environment, operations)
        try {
            root.parse(command)
            return 0
        } catch (e: CliktError) {
            showResult(root, e)
            return e.statusCode
        }
    }

    private fun prodOnlyGroups(): List<String> {
        val everywhere = commandsOf(Environment.DEV, operations).registeredSubcommandNames()
        return commandsOf(Environment.PROD, operations).registeredSubcommandNames() - everywhere.toSet()
    }

    private fun showResult(root: CoreCliktCommand, result: CliktError) {
        val message = root.getFormattedHelp(result) ?: return
        if (result.printError) console.showError(message) else console.show(message)
    }

    private companion object {
        const val WRONG_USAGE = 2
        const val GROUP_WIDTH = 12
        val LEAVE = setOf("exit", "quit")
    }
}
