package com.bookk.cli.command.infra

import com.bookk.cli.ansible.Playbook
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.command.base.ProgramCommand
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class InfraCheckCommand(private val playbooks: Playbooks) : ProgramCommand(
    name = "check",
    summary = "Show what applying the infrastructure would change, without changing anything",
) {
    private val tags by option("--tags").help("Only these parts, separated by commas, such as nginx,vpn")

    override fun runProgram(): Int {
        return playbooks.check(Playbook("site.yml", tags))
    }
}
