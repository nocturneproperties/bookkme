package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.ExitCode
import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parsers.CommandLineParser

internal class Menu(
    private val build: CliBuild,
    private val operations: Operations,
    private val runner: CommandRunner,
    private val console: Console,
) {

    fun open(environment: Environment): Int {
        console.show("\n  BookkMe · ${environment.title} · $build\n\n${textOf(environment)}\n")
        while (true) {
            val answer = console.ask("> ")?.trim() ?: return ExitCode.SUCCESS
            if (answer in LEAVE) return ExitCode.SUCCESS
            run(environment, answer)
        }
    }

    private fun textOf(environment: Environment): String {
        val commands = commandsOf(environment, operations).registeredSubcommands().map(::lineOf)
        val help = "\n  Type a command, such as '${exampleFor(environment)}', or 'exit'."
        return (commands + help).joinToString("\n")
    }

    private fun exampleFor(environment: Environment): String {
        return when (environment) {
            Environment.PROD -> "infra check --tags nginx"
            Environment.DEV -> "status"
        }
    }

    private fun lineOf(command: CoreCliktCommand): String {
        val title = command.commandName.replaceFirstChar(Char::uppercase).padEnd(TITLE_WIDTH)
        val subcommands = command.registeredSubcommands().joinToString(" · ") { it.commandName }
        return "  $title${subcommands.ifEmpty { summaryOf(command) }}"
    }

    private fun summaryOf(command: CoreCliktCommand): String {
        return (command as? BookkmeCommand)?.summary.orEmpty()
    }

    private fun run(environment: Environment, answer: String) {
        val command = wordsOf(answer)
        if (command.isNotEmpty()) runner.run(environment, command)
    }

    private fun wordsOf(answer: String): List<String> {
        return try {
            CommandLineParser.tokenize(answer)
        } catch (e: CliktError) {
            console.showError(e.message ?: "Can't read '$answer'")
            emptyList()
        }
    }

    private companion object {
        const val TITLE_WIDTH = 12
        val LEAVE = setOf("exit", "quit")
    }
}
