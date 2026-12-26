package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions
import com.bookk.cli.system.UtcTime

internal class OpenRecovery(
    private val environment: Environment,
    private val accounts: Accounts,
    private val questions: OperatorQuestions,
    private val console: Console,
) {

    operator fun invoke(hours: Int, request: Int?, onlyCheck: Boolean) {
        accounts.requireReady(changes = !onlyCheck)
        val number = if (onlyCheck) null else questions.requestNumber(request)
        val email = questions.email()

        val account = accounts.find(email)
        console.show(account.describe())
        console.show("  Will do    open recovery on ${environment.title} for $hours hours from now\n")
        if (account.isDemo) throw CommandRefused("A demo account can't be recovered. Nothing was changed.")
        if (number != null) open(AccountChange(email, account.id, number), hours)
    }

    private fun open(change: AccountChange, hours: Int) {
        console.requireConfirmation("Open recovery on ${environment.title} for $hours hours?")
        val until = accounts.openRecovery(change, hours)
        console.show("✓ Recovery is open until ${UtcTime.textOf(until)} · recorded under request ${change.request}")
    }
}
