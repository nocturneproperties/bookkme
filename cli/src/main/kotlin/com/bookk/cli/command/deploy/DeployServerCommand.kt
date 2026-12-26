package com.bookk.cli.command.deploy

import com.bookk.cli.ansible.Playbook
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.command.base.ProgramCommand
import com.bookk.cli.command.base.Version
import com.bookk.cli.release.ServerReleases
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.check
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class DeployServerCommand(
    private val playbooks: Playbooks,
    private val serverReleases: ServerReleases,
) : ProgramCommand(name = "server", summary = "Deploy a published server version, or go back to one") {
    private val version by argument()
        .help("The version to run, such as 0.25.0")
        .check("must be ${Version.EXPECTED}", Version::isValid)
    private val first by option("--first").flag().help("Create the server's stack, on a new installation only")
    private val stopFirst by option("--stop-first").flag()
        .help("Stop the old server before the new one starts, when the release notes ask for it")
    private val check by option("--check").flag().help("Only show what would change")

    override fun runProgram(): Int {
        serverReleases.requireSupported(version)

        val playbook = Playbook(file = "deploy.yml", variables = variables())
        return if (check) playbooks.check(playbook) else playbooks.apply(playbook, question())
    }

    private fun variables(): Map<String, String> {
        return buildMap {
            put("version", version)
            if (first) put("allow_new_stacks", "true")
            if (stopFirst) put("stop_first", "true")
        }
    }

    private fun question(): String {
        val order = if (stopFirst) ", stopping the old one first" else ""
        return "Deploy server $version to PRODUCTION$order?"
    }
}
