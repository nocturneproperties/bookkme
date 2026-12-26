package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class KeepAccount(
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
        requireDeletion(account)
        console.show("  Will do    cancel the deletion ${describeDeletion(account)} on ${environment.title}\n")
        if (number != null) keep(AccountChange(email, account.id, number))
    }

    private fun requireDeletion(account: Account) {
        if (account.isErasureRequested) {
            throw CommandRefused("The account is being erased, which can't be cancelled. Nothing was changed.")
        }
        if (account.isCancellationRequested) {
            throw CommandRefused("Cancelling the deletion is already requested. Nothing was changed.")
        }
        if (!account.isDeletionPending) {
            throw CommandRefused("No deletion is scheduled for the account. Nothing was changed.")
        }
    }

    private fun describeDeletion(account: Account): String {
        return account.deletionTime?.let { "scheduled for $it" } ?: "that was just requested"
    }

    private fun keep(change: AccountChange) {
        console.requireConfirmation("Cancel the deletion on ${environment.title}?")
        accounts.cancelDeletion(change)
        console.show("✓ The cancellation is requested · recorded under request ${change.request}")
        console.show("  The server cancels the deletion within a minute and tells the person.")
    }
}
