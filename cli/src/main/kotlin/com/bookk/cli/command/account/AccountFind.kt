package com.bookk.cli.command.account

import com.bookk.cli.account.Accounts
import com.bookk.cli.command.OperatorQuestions
import com.bookk.cli.system.Console
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand

internal class AccountFind(
    private val accounts: Accounts,
    private val console: Console,
) : CoreCliktCommand(name = "find") {
    private val questions = OperatorQuestions(console)

    override fun help(context: Context): String {
        return "Find an account by its email address and show its id, state, hold and recovery"
    }

    override fun run() {
        accounts.requireReady(changes = false)
        val account = accounts.find(questions.email())
        console.show("\n  Found      ${account.describe()}\n  Account    ${account.id}")
    }
}
