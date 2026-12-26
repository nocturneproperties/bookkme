package com.bookk.cli.command.dev

import com.bookk.cli.command.base.ProgramCommand
import com.bookk.cli.dev.RunProxies
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class DevProxyCommand(private val runProxies: RunProxies) : ProgramCommand(
    name = "proxy",
    summary = "Let one phone reach the stack through this machine, until Ctrl+C",
) {
    private val phone by option("--phone")
        .help("The phone's address, needed only the first time and when it changes")

    override fun runProgram(): Int {
        return runProxies(phone)
    }
}
