package com.bookk.cli.account

import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class FindAccount(
    private val accounts: Accounts,
    private val questions: OperatorQuestions,
    private val console: Console,
) {

    operator fun invoke() {
        accounts.requireReady(changes = false)

        val account = accounts.find(questions.email())
        console.show(account.describe())
    }
}
