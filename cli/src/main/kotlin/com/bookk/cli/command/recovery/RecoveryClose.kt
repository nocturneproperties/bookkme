package com.bookk.cli.command.recovery

import com.bookk.cli.CommandRefused
import com.bookk.cli.account.AccountChange
import com.bookk.cli.account.Accounts
import com.bookk.cli.command.Environment
import com.bookk.cli.command.OperatorQuestions
import com.bookk.cli.system.Console
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int

internal class RecoveryClose(
    private val environment: Environment,
    private val accounts: Accounts,
    private val console: Console,
) : CoreCliktCommand(name = "close") {
    private val questions = OperatorQuestions(console)
    private val request by option("--request").int().help("The number of the request, asked for when left out")
    private val check by option("--check").flag().help("Only show the account and what would change")

    override fun help(context: Context): String {
        return "Close account recovery before its time runs out"
    }

    override fun run() {
        accounts.requireReady(changes = !check)
        val number = if (check) null else questions.requestNumber(request)
        val email = questions.email()
        val account = accounts.find(email)

        console.show("\n  Found      ${account.describe()}\n  Account    ${account.id}")
        if (account.recoveryUntil == null) throw CommandRefused("Recovery is already closed. Nothing was changed.")
        console.show("  Will do    close recovery on ${environment.title}\n")
        if (number != null) close(AccountChange(email, account.id, number))
    }

    private fun close(change: AccountChange) {
        console.requireConfirmation("Close recovery on ${environment.title}?")
        accounts.closeRecovery(change)
        console.show("✓ Recovery is closed · recorded under request ${change.request}")
    }
}
