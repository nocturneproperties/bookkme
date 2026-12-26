package com.bookk.cli.command.recovery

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

internal class RecoveryAnnounce(
    private val environment: Environment,
    private val accounts: Accounts,
    private val console: Console,
) : CoreCliktCommand(name = "announce") {
    private val questions = OperatorQuestions(console)
    private val request by option("--request").int().help("The number of the request, asked for when left out")
    private val check by option("--check").flag().help("Only show how many people would be told")

    override fun help(context: Context): String {
        return "Tell everyone whose recovery is waiting to update the app, and restart their 7 days"
    }

    override fun run() {
        accounts.requireReady(changes = !check)
        val waiting = accounts.countWaiting()

        console.show("\n  Found      ${accountsText(waiting)} waiting for the notice")
        if (waiting == 0) return console.show("  Will do    nothing")
        console.show("  Will do    email and notify them from ${environment.title}, which can't be undone\n")
        if (!check) announce(questions.requestNumber(request), waiting)
    }

    private fun announce(number: Int, waiting: Int) {
        console.requireConfirmation("Send the notice for ${accountsText(waiting)} on ${environment.title}?")
        val requested = accounts.announceRecovery(number, waiting)
        console.show(
            "✓ The notice is requested for ${accountsText(requested)} · recorded under request $number\n" +
                "  The server sends it to at most 100 people every 5 minutes.",
        )
    }

    private fun accountsText(count: Int): String {
        return if (count == 1) "1 account" else "$count accounts"
    }
}
