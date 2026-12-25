package com.bookk.cli.command

import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.server.ServerReleases
import com.bookk.cli.vault.Vault

internal class Operations(
    val playbooks: Playbooks,
    val vault: Vault,
    val serverReleases: ServerReleases,
)
