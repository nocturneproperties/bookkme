package com.bookk.cli.command.backup

import com.bookk.cli.ansible.Playbook
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.command.base.ProgramCommand

internal class BackupFetchCommand(private val playbooks: Playbooks) : ProgramCommand(
    name = "fetch",
    summary = "Copy the encrypted backups to this machine, without changing production",
) {
    override fun runProgram(): Int {
        return playbooks.run(Playbook("fetch-backups.yml"))
    }
}
