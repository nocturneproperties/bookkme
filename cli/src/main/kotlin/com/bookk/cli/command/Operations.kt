package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.access.CheckAccess
import com.bookk.cli.account.AccountOperations
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.backup.BackupOperations
import com.bookk.cli.dev.DevOperations
import com.bookk.cli.event.EventOperations
import com.bookk.cli.flag.FlagOperations
import com.bookk.cli.legal.LegalOperations
import com.bookk.cli.release.ServerReleases
import com.bookk.cli.release.UpdateCli
import com.bookk.cli.vault.VaultOperations

internal class Operations(
    val accounts: Map<Environment, AccountOperations>,
    val legal: Map<Environment, LegalOperations>,
    val flags: Map<Environment, FlagOperations>,
    val events: Map<Environment, EventOperations>,
    val playbooks: Playbooks,
    val serverReleases: ServerReleases,
    val backups: BackupOperations,
    val vault: VaultOperations,
    val checkAccess: CheckAccess,
    val dev: DevOperations,
    val updateCli: UpdateCli,
)
