package com.bookk.cli.command.account

import com.bookk.cli.account.FindAccount
import com.bookk.cli.command.base.BookkmeCommand

internal class AccountFindCommand(private val findAccount: FindAccount) : BookkmeCommand(
    name = "find",
    summary = "Find an account by its email address and show its id, state, hold and recovery",
) {
    override fun run() {
        findAccount()
    }
}
