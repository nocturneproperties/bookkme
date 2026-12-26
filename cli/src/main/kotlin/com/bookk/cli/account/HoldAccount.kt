package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class HoldAccount(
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
        requireHoldable(account)
        console.show("  Will do    put the account on hold on ${environment.title}, so nothing deletes it\n")
        if (number != null) hold(AccountChange(email, account.id, number))
    }

    private fun requireHoldable(account: Account) {
        if (account.isOnHold) throw CommandRefused("The account is already on hold. Nothing was changed.")
        if (account.isErasureRequested) {
            throw CommandRefused("The account's erasure is already requested. Nothing was changed.")
        }
        if (account.isDeletionRequested) {
            throw CommandRefused(
                "The server is just scheduling the account's deletion. Nothing was changed. Try again in a minute.",
            )
        }
    }

    private fun hold(change: AccountChange) {
        console.requireConfirmation("Put the account on hold on ${environment.title}?")
        accounts.hold(change)
        console.show("✓ The account is on hold · recorded under request ${change.request}")
    }
}
