package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.ExitCode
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
        val groups = commandsOf(environment, operations).registeredSubcommands().map(::lineOf)
        val help = "\n  Type a command, such as 'infra check --tags nginx', or 'exit'."
        return (groups + help).joinToString("\n")
    }

    private fun lineOf(group: CoreCliktCommand): String {
        val title = group.commandName.replaceFirstChar(Char::uppercase).padEnd(TITLE_WIDTH)
        val commands = group.registeredSubcommands().joinToString(" · ") { it.commandName }
        return "  $title$commands"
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
