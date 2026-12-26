package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class ReleaseAccount(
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
        if (!account.isOnHold) throw CommandRefused("The account isn't on hold. Nothing was changed.")
        console.show("  Will do    lift the hold on ${environment.title}\n${describeDeletion(account)}")
        if (number != null) release(AccountChange(email, account.id, number))
    }

    private fun describeDeletion(account: Account): String {
        if (!account.isDeletionPending) return ""
        return "\n  The scheduled deletion goes on: the account is erased on ${account.deletionTime}, " +
            "or within the hour if that has passed.\n"
    }

    private fun release(change: AccountChange) {
        console.requireConfirmation("Lift the hold on ${environment.title}?")
        accounts.release(change)
        console.show("✓ The hold is lifted · recorded under request ${change.request}")
    }
}
