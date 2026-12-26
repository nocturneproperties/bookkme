package com.bookk.cli.ansible

import com.bookk.cli.ExitCode
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.bookk.cli.system.Programs

internal class Playbooks(
    private val build: CliBuild,
    private val ansible: Ansible,
    private val programs: Programs,
    private val console: Console,
) {

    fun check(playbook: Playbook): Int {
        return start(playbook, CHECK_MODE)
    }

    fun apply(playbook: Playbook, question: String, hasPreview: Boolean = true): Int {
        build.requireRelease()

        val checked = if (hasPreview) preview(playbook) else ExitCode.SUCCESS
        if (checked != ExitCode.SUCCESS) return checked

        console.requireConfirmation(question)
        return run(playbook)
    }

    fun run(playbook: Playbook): Int {
        build.requireRelease()

        return start(playbook)
    }

    private fun preview(playbook: Playbook): Int {
        console.show("Checking what this changes. You are asked before anything happens.")
        val exitCode = check(playbook)
        if (exitCode != ExitCode.SUCCESS) console.showError("The check failed, so nothing was changed.")
        return exitCode
    }

    private fun start(playbook: Playbook, mode: List<String> = emptyList()): Int {
        return ansible.preparedWithOperatorFiles { place ->
            programs.run(commandOf(playbook, mode), place.copy(environment = place.environment + release()))
        }
    }

    private fun commandOf(playbook: Playbook, mode: List<String>): List<String> {
        return buildList {
            add("ansible-playbook")
            add("playbooks/${playbook.file}")
            addAll(mode)
            if (playbook.tags != null) addAll(listOf("--tags", playbook.tags))
            playbook.variables.forEach { (name, value) -> addAll(listOf("--extra-vars", "$name=$value")) }
        }
    }

    private fun release(): Pair<String, String> {
        return "BOOKKME_RELEASE" to build.version
    }

    private companion object {
        val CHECK_MODE = listOf("--check", "--diff")
    }
}
