package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class EraseAccount(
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
        account.requireErasable(environment)
        requireNoDeletion(account)
        console.show("  Will do    erase ${account.describeErased()} on ${environment.title} in 7 days\n")
        if (number != null) schedule(AccountChange(email, account.id, number))
    }

    private fun requireNoDeletion(account: Account) {
        if (account.isCancellationRequested) {
            throw CommandRefused(
                "The server is just cancelling the account's deletion. Nothing was changed. Try again in a minute.",
            )
        }
        if (account.isDeletionPending) {
            val date = account.deletionTime?.let { " for $it" }.orEmpty()
            throw CommandRefused(
                "The account's deletion is already scheduled$date. Nothing was changed. If it can't wait, " +
                    "'bookkme ${environment.word} account erase --now' erases the account at once.",
            )
        }
    }

    private fun schedule(change: AccountChange) {
        console.requireConfirmation("Erase the account on ${environment.title} in 7 days?")
        accounts.scheduleErasure(change)
        console.show("✓ The erasure in 7 days is requested · recorded under request ${change.request}")
        console.show(
            "  The server schedules it within a minute and tells the person. Until it is due, " +
                "'bookkme ${environment.word} account keep' cancels it.",
        )
    }
}
