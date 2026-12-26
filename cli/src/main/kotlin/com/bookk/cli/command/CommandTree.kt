package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.command.access.accessCommands
import com.bookk.cli.command.account.accountCommands
import com.bookk.cli.command.backup.backupCommands
import com.bookk.cli.command.base.CommandGroup
import com.bookk.cli.command.deploy.deployCommands
import com.bookk.cli.command.event.eventCommands
import com.bookk.cli.command.flag.flagCommands
import com.bookk.cli.command.infra.infraCommands
import com.bookk.cli.command.legal.legalCommands
import com.bookk.cli.command.recovery.recoveryCommands
import com.bookk.cli.command.vault.vaultCommands
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun commandsOf(environment: Environment, operations: Operations): CoreCliktCommand {
    val everywhere = commandsForEvery(environment, operations)
    val groups = when (environment) {
        Environment.PROD -> everywhere + prodOnlyCommands(operations)
        Environment.DEV -> everywhere
    }
    return CommandGroup(name = "bookkme ${environment.word}", summary = "Commands for ${environment.title}")
        .subcommands(groups)
}

internal fun prodOnlyCommands(operations: Operations): List<CoreCliktCommand> {
    return listOf(
        deployCommands(operations.playbooks, operations.serverReleases),
        infraCommands(operations.playbooks),
        backupCommands(operations.backups, operations.playbooks),
        vaultCommands(operations.vault),
        accessCommands(operations.checkAccess),
    )
}

private fun commandsForEvery(environment: Environment, operations: Operations): List<CoreCliktCommand> {
    val accounts = operations.accounts.getValue(environment)
    val legal = operations.legal.getValue(environment)
    val flags = operations.flags.getValue(environment)
    val events = operations.events.getValue(environment)
    return listOf(
        accountCommands(accounts),
        recoveryCommands(accounts),
        legalCommands(legal),
        flagCommands(flags),
        eventCommands(events),
    )
}
