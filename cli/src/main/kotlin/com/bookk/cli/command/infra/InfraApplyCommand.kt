package com.bookk.cli.command.infra

import com.bookk.cli.ansible.Playbook
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.command.base.ProgramCommand
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class InfraApplyCommand(private val playbooks: Playbooks) : ProgramCommand(
    name = "apply",
    summary = "Show what this release's infrastructure changes, then apply it",
) {
    private val tags by option("--tags").help("Only these parts, separated by commas, such as nginx,vpn")

    override fun runProgram(): Int {
        val parts = tags ?: "the whole infrastructure"
        return playbooks.apply(Playbook("site.yml", tags), question = "Apply $parts to PRODUCTION?")
    }
}
