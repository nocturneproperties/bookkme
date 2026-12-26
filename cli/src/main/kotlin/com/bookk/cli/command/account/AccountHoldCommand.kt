package com.bookk.cli.command.account

import com.bookk.cli.account.HoldAccount
import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class AccountHoldCommand(private val holdAccount: HoldAccount) : BookkmeCommand(
    name = "hold",
    summary = "Keep an account from being deleted, by anyone or anything, until the hold is lifted",
) {
    private val request by requestOption()
    private val check by option("--check").flag().help("Only show the account and what would change")

    override fun run() {
        holdAccount(request, onlyCheck = check)
    }
}
