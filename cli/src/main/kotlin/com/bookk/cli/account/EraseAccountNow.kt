package com.bookk.cli.account

import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class EraseAccountNow(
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
        console.show(
            "  Will do    erase ${account.describeErased()} on ${environment.title} now, which can't be undone\n",
        )
        if (number != null) erase(account, AccountChange(email, account.id, number))
    }

    private fun erase(account: Account, change: AccountChange) {
        console.requireTyped(
            prompt = "Type the account id to erase it on ${environment.title}: ",
            expected = account.id.toString(),
            refusal = "That isn't the id of the account. Nothing was changed.",
        )
        accounts.eraseNow(change, account.businesses)
        console.show("✓ The erasure is requested · recorded under request ${change.request}")
        console.show("  The server erases the account within a minute. After that, account find no longer finds it.")
    }
}
