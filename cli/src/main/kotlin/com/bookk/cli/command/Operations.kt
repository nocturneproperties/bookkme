package com.bookk.cli.command

import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.vault.Vault

internal class Operations(val playbooks: Playbooks, val vault: Vault)
