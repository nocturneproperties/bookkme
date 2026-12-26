package com.bookk.cli.command.recovery

import com.bookk.cli.account.AccountOperations
import com.bookk.cli.command.base.CommandGroup
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun recoveryCommands(accounts: AccountOperations): CoreCliktCommand {
    return CommandGroup(name = "recovery", summary = "Getting people without a passkey back in").subcommands(
        RecoveryOpenCommand(accounts.openRecovery),
        RecoveryCloseCommand(accounts.closeRecovery),
        RecoveryAnnounceCommand(accounts.announceRecovery),
    )
}
