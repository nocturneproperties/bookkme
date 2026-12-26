package com.bookk.cli.ansible

import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Programs

internal class AnsiblePlaybooks(
    private val build: CliBuild,
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val programs: Programs,
    private val console: Console,
) : Playbooks {

    override fun check(playbook: Playbook): Int {
        return start(playbook, CHECK_MODE)
    }

    override fun apply(playbook: Playbook, question: String, hasPreview: Boolean): Int {
        build.requireRelease()

        val checked = if (hasPreview) preview(playbook) else SUCCESS
        if (checked != SUCCESS) return checked

        console.requireConfirmation(question)
        return run(playbook)
    }

    override fun run(playbook: Playbook): Int {
        build.requireRelease()

        return start(playbook)
    }

    private fun preview(playbook: Playbook): Int {
        console.show("Checking what this changes. You are asked before anything happens.")
        val exitCode = check(playbook)
        if (exitCode != SUCCESS) console.showError("The check failed, so nothing was changed.")
        return exitCode
    }

    private fun start(playbook: Playbook, mode: List<String> = emptyList()): Int {
        operatorFolder.requireVault()

        return ansible.prepared { place ->
            operatorFolder.linkInto(place.folder)
            programs.run(commandOf(playbook, mode), place.copy(environment = place.environment + release()))
        }
    }

    private fun release(): Pair<String, String> {
        return "BOOKKME_RELEASE" to build.version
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

    private companion object {
        const val SUCCESS = 0
        val CHECK_MODE = listOf("--check", "--diff")
    }
}
