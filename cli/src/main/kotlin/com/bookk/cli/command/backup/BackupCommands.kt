package com.bookk.cli.command.backup

import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.backup.BackupOperations
import com.bookk.cli.command.base.CommandGroup
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun backupCommands(backups: BackupOperations, playbooks: Playbooks): CoreCliktCommand {
    return CommandGroup(name = "backup", summary = "The database backups, on this machine").subcommands(
        BackupFetchCommand(playbooks),
        BackupDrillCommand(backups.drill),
        BackupRehearseCommand(backups.rehearseVersion, backups.rehearseCheckout),
    )
}
