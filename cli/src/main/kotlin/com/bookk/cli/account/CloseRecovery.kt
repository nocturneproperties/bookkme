package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class CloseRecovery(
    private val environment: Environment,
    private val accounts: Accounts,
    private val questions: OperatorQuestions,
    private val console: Console,
) {

    operator fun invoke(request: Int?, onlyCheck: Boolean) {
        accounts.requireReady(changes = !onlyCheck)
        val number = if (onlyCheck) null else questions.requestNumber(request)
        val email = questions.email()

        val account = accounts.find(email)
        console.show(account.describe())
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
