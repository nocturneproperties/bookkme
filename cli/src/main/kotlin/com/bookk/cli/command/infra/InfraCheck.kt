package com.bookk.cli.command.infra

import com.bookk.cli.ansible.PlaybookRun
import com.bookk.cli.ansible.Playbooks
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class InfraCheck(private val playbooks: Playbooks) : CoreCliktCommand(name = "check") {
    private val tags by option("--tags").help("Only these parts, separated by commas, such as nginx,vpn")

    override fun help(context: Context): String {
        return "Show what applying the infrastructure would change, without changing anything"
    }

    override fun run() {
        val exitCode = playbooks.run(PlaybookRun(playbook = "site.yml", isCheck = true, tags = tags))
        if (exitCode != 0) throw ProgramResult(exitCode)
    }
}
