package com.bookk.cli.command.recovery

import com.bookk.cli.CommandRefused
import com.bookk.cli.account.Account
import com.bookk.cli.account.AccountChange
import com.bookk.cli.account.Accounts
import com.bookk.cli.command.Environment
import com.bookk.cli.command.OperatorQuestions
import com.bookk.cli.system.Console
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.restrictTo

internal class RecoveryOpen(
    private val environment: Environment,
    private val accounts: Accounts,
    private val console: Console,
) : CoreCliktCommand(name = "open") {
    private val questions = OperatorQuestions(console)
    private val hours by option("--hours").int().restrictTo(1..720).default(48)
        .help("How long recovery stays open, from 1 to 720 hours, 48 by default")
    private val request by option("--request").int().help("The number of the request, asked for when left out")
    private val check by option("--check").flag().help("Only show the account and what would change")

    override fun help(context: Context): String {
        return "Let someone who lost every passkey back into their account"
    }

    override fun run() {
        accounts.requireReady(changes = !check)
        val number = if (check) null else questions.requestNumber(request)
        val email = questions.email()
        val account = accounts.find(email)

        console.show(
            "\n  Found      ${account.describe()}\n  Account    ${account.id}\n" +
                "  Will do    open recovery on ${environment.title} for $hours hours from now\n",
        )
        if (account.isDemo) throw CommandRefused("A demo account can't be recovered. Nothing was changed.")
        if (number != null) open(AccountChange(email, account.id, number))
    }

    private fun open(change: AccountChange) {
        console.requireConfirmation("Open recovery on ${environment.title} for $hours hours?")
        val until = accounts.openRecovery(change, hours)
        console.show("✓ Recovery is open until ${Account.textOf(until)} · recorded under request ${change.request}")
    }
}
