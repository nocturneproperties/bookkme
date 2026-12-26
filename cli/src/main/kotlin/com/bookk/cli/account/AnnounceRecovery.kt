package com.bookk.cli.account

import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class AnnounceRecovery(
    private val environment: Environment,
    private val accounts: Accounts,
    private val questions: OperatorQuestions,
    private val console: Console,
) {

    operator fun invoke(request: Int?, onlyCheck: Boolean) {
        accounts.requireReady(changes = !onlyCheck)

        val waiting = accounts.countWaiting()
        console.show("\n  Found      ${accountsText(waiting)} waiting for the notice")
        if (waiting == 0) return console.show("  Will do    nothing")
        console.show("  Will do    email and notify them from ${environment.title}, which can't be undone\n")
        if (!onlyCheck) announce(questions.requestNumber(request), waiting)
    }

    private fun accountsText(count: Int): String {
        return if (count == 1) "1 account" else "$count accounts"
    }

    private fun announce(number: Int, waiting: Int) {
        console.requireConfirmation("Send the notice for ${accountsText(waiting)} on ${environment.title}?")
        val requested = accounts.announceRecovery(number, waiting)
        console.show("✓ The notice is requested for ${accountsText(requested)} · recorded under request $number")
        console.show("  The server sends it to at most 100 people every 5 minutes.")
    }
}
