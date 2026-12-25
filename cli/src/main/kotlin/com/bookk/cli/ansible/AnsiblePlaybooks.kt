package com.bookk.cli.ansible

import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Programs
import kotlin.io.path.createSymbolicLinkPointingTo

internal class AnsiblePlaybooks(
    private val build: CliBuild,
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val programs: Programs,
) : Playbooks {

    override fun run(run: PlaybookRun): Int {
        if (!run.isCheck) build.requireRelease()
        operatorFolder.requireVault()

        return ansible.prepared { place ->
            place.folder.resolve(VAULT).createSymbolicLinkPointingTo(operatorFolder.vault)
            programs.run(commandOf(run), place)
        }
    }

    private fun commandOf(run: PlaybookRun): List<String> {
        return buildList {
            add("ansible-playbook")
            add("playbooks/${run.playbook}")
            if (run.isCheck) addAll(listOf("--check", "--diff"))
            if (run.tags != null) addAll(listOf("--tags", run.tags))
        }
    }

    private companion object {
        const val VAULT = "inventory/group_vars/all/vault.yml"
    }
}
