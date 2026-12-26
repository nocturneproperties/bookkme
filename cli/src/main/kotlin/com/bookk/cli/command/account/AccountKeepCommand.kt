package com.bookk.cli.command.account

import com.bookk.cli.account.KeepAccount
import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class AccountKeepCommand(private val keepAccount: KeepAccount) : BookkmeCommand(
    name = "keep",
    summary = "Cancel the deletion of an account that is scheduled but not due yet",
) {
    private val request by requestOption()
    private val check by option("--check").flag().help("Only show the account and what would change")

    override fun run() {
        keepAccount(request, onlyCheck = check)
    }
}
