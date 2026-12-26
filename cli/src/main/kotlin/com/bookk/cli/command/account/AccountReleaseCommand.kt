package com.bookk.cli.command.account

import com.bookk.cli.account.ReleaseAccount
import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class AccountReleaseCommand(private val releaseAccount: ReleaseAccount) : BookkmeCommand(
    name = "release",
    summary = "Lift the hold on an account",
) {
    private val request by requestOption()
    private val check by option("--check").flag().help("Only show the account and what would change")

    override fun run() {
        releaseAccount(request, onlyCheck = check)
    }
}
