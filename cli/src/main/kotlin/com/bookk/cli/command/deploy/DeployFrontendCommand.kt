package com.bookk.cli.command.deploy

import com.bookk.cli.ansible.Playbook
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.command.base.ProgramCommand
import com.bookk.cli.command.base.Version
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.check
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class DeployFrontendCommand(
    name: String,
    private val title: String,
    private val playbooks: Playbooks,
) : ProgramCommand(name, summary = "Deploy a published $title version, or go back to one") {
    private val version by argument()
        .help("The version to run, such as 1.0.0")
        .check("must be ${Version.EXPECTED}", Version::isValid)
    private val first by option("--first").flag().help("Create the $title's stack, the first time only")
    private val check by option("--check").flag().help("Only show what would change")

    override fun runProgram(): Int {
        val playbook = Playbook(file = "deploy-$commandName.yml", variables = variables())
        val question = "Deploy $title $version to PRODUCTION?"
        return if (check) playbooks.check(playbook) else playbooks.apply(playbook, question)
    }

    private fun variables(): Map<String, String> {
        return buildMap {
            put("version", version)
            if (first) put("allow_new_stacks", "true")
        }
    }
}
