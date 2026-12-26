package com.bookk.cli.command

import com.bookk.cli.access.ServerAccess
import com.bookk.cli.account.Accounts
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.backup.Backups
import com.bookk.cli.server.ServerReleases
import com.bookk.cli.system.Console
import com.bookk.cli.vault.Vault

internal class Operations(
    val playbooks: Playbooks,
    val vault: Vault,
    val backups: Backups,
    val serverReleases: ServerReleases,
    val access: ServerAccess,
    val accounts: Map<Environment, Accounts>,
    val console: Console,
)
