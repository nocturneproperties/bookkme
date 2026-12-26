package com.bookk.cli.command.account

import com.bookk.cli.account.AccountOperations
import com.bookk.cli.command.base.CommandGroup
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.subcommands

internal fun accountCommands(accounts: AccountOperations): CoreCliktCommand {
    return CommandGroup(name = "account", summary = "The accounts of the people who use BookkMe").subcommands(
        AccountFindCommand(accounts.find),
    )
}
