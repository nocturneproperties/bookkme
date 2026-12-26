package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.ExitCode
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console

internal class BookkmeCli(
    private val build: CliBuild,
    private val console: Console,
    operations: Operations,
) {
    private val runner = CommandRunner(operations, console)
    private val menu = Menu(build, operations, runner, console)

    fun run(args: List<String>): Int {
        if (args == listOf("--version")) return showVersion()
        if (runner.needsNoEnvironment(args)) return runner.runWithoutEnvironment(args)
        val environment = Environment.of(args.firstOrNull()) ?: return refuseWithoutEnvironment(args)

        val command = args.drop(1)
        return if (command.isEmpty()) menu.open(environment) else runner.run(environment, command)
    }

    private fun showVersion(): Int {
        console.show(build.toString())
        return ExitCode.SUCCESS
    }

    private fun refuseWithoutEnvironment(args: List<String>): Int {
        val fullCommands = Environment.entries.joinToString("\n") { environment ->
            (listOf("  bookkme", environment.word) + args).joinToString(" ")
        }
        console.showError("Nothing was done. Say which environment you mean:\n\n$fullCommands")
        return ExitCode.WRONG_USAGE
    }
}
