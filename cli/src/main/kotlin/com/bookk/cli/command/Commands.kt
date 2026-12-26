package com.bookk.cli.command

import com.bookk.cli.command.access.AccessCheck
import com.bookk.cli.command.account.AccountFind
import com.bookk.cli.command.backup.BackupDrill
import com.bookk.cli.command.backup.BackupFetch
import com.bookk.cli.command.backup.BackupRehearse
import com.bookk.cli.command.deploy.DeployFrontend
import com.bookk.cli.command.deploy.DeployServer
import com.bookk.cli.command.infra.InfraApply
import com.bookk.cli.command.infra.InfraBootstrap
import com.bookk.cli.command.infra.InfraCheck
import com.bookk.cli.command.recovery.RecoveryAnnounce
import com.bookk.cli.command.recovery.RecoveryClose
import com.bookk.cli.command.recovery.RecoveryOpen
import com.bookk.cli.command.vault.VaultCreate
import com.bookk.cli.command.vault.VaultEdit
import com.bookk.cli.command.vault.VaultUpdate
import com.bookk.cli.command.vault.VaultView
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun commandsOf(environment: Environment, operations: Operations): CoreCliktCommand {
    val root = CommandGroup(name = "bookkme ${environment.word}", summary = "Commands for ${environment.title}")
    return when (environment) {
        Environment.PROD -> root.subcommands(
            account(environment, operations),
            recovery(environment, operations),
            deploy(operations),
            infra(operations),
            backup(operations),
            vault(operations),
            access(operations),
        )

        Environment.DEV -> root.subcommands(
            account(environment, operations),
            recovery(environment, operations),
        )
    }
}

private fun account(environment: Environment, operations: Operations): CoreCliktCommand {
    return CommandGroup(name = "account", summary = "The accounts of the people who use BookkMe").subcommands(
        AccountFind(operations.accounts.getValue(environment), operations.console),
    )
}

private fun recovery(environment: Environment, operations: Operations): CoreCliktCommand {
    val accounts = operations.accounts.getValue(environment)
    return CommandGroup(name = "recovery", summary = "Getting people without a passkey back in").subcommands(
        RecoveryOpen(environment, accounts, operations.console),
        RecoveryClose(environment, accounts, operations.console),
        RecoveryAnnounce(environment, accounts, operations.console),
    )
}

private fun deploy(operations: Operations): CoreCliktCommand {
    return CommandGroup(name = "deploy", summary = "The versions production runs").subcommands(
        DeployServer(operations.playbooks, operations.serverReleases),
        DeployFrontend(name = "site", title = "website", operations.playbooks),
        DeployFrontend(name = "webapp", title = "web app", operations.playbooks),
    )
}

private fun infra(operations: Operations): CoreCliktCommand {
    return CommandGroup(name = "infra", summary = "The servers and the stacks around the app").subcommands(
        InfraCheck(operations.playbooks),
        InfraApply(operations.playbooks),
        InfraBootstrap(operations.playbooks),
    )
}

private fun backup(operations: Operations): CoreCliktCommand {
    return CommandGroup(name = "backup", summary = "The database backups, on this machine").subcommands(
        BackupFetch(operations.playbooks),
        BackupDrill(operations.backups),
        BackupRehearse(operations.backups),
    )
}

private fun vault(operations: Operations): CoreCliktCommand {
    return CommandGroup(name = "vault", summary = "The encrypted file with every production secret").subcommands(
        VaultCreate(operations.vault),
        VaultUpdate(operations.vault),
        VaultEdit(operations.vault),
        VaultView(operations.vault),
    )
}

private fun access(operations: Operations): CoreCliktCommand {
    return CommandGroup(name = "access", summary = "Your SSH access to the servers").subcommands(
        AccessCheck(operations.access),
    )
}
