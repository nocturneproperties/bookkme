package com.bookk.cli.command.account

import com.bookk.cli.account.EraseAccount
import com.bookk.cli.account.EraseAccountNow
import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class AccountEraseCommand(
    private val eraseAccount: EraseAccount,
    private val eraseAccountNow: EraseAccountNow,
) : BookkmeCommand(
    name = "erase",
    summary = "Erase an account and everything it owns in 7 days, for someone who can't do it in the app",
) {
    private val now by option("--now").flag().help("Erase it within a minute, which nobody can cancel")
    private val request by requestOption()
    private val check by option("--check").flag().help("Only show the account and what would change")

    override fun run() {
        if (now) eraseAccountNow(request, onlyCheck = check) else eraseAccount(request, onlyCheck = check)
    }
}
