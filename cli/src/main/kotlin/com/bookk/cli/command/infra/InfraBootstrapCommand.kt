package com.bookk.cli.command.infra

import com.bookk.cli.ansible.Playbook
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.command.base.ProgramCommand
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class InfraBootstrapCommand(private val playbooks: Playbooks) : ProgramCommand(
    name = "bootstrap",
    summary = "Set up new servers, and create the infrastructure stacks that don't exist yet",
) {
    private val tags by option("--tags").help("Only these parts, separated by commas, such as backup")
    private val check by option("--check").flag()
        .help("Only show what would change, which works once the servers are set up")

    override fun runProgram(): Int {
        val playbook = Playbook("site.yml", tags, variables = mapOf("allow_new_stacks" to "true"))
        return if (check) playbooks.check(playbook) else playbooks.apply(playbook, question(), hasPreview = false)
    }

    private fun question(): String {
        val parts = tags ?: "the whole infrastructure"
        return "Set up $parts on PRODUCTION, creating missing stacks, without a preview?"
    }
}
