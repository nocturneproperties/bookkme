package com.bookk.cli.account

import com.bookk.cli.Environment
import com.bookk.cli.system.Console

internal class AccountOperations(environment: Environment, accounts: Accounts, console: Console) {
    private val questions = OperatorQuestions(console)

    val find = FindAccount(accounts, questions, console)
    val openRecovery = OpenRecovery(environment, accounts, questions, console)
    val closeRecovery = CloseRecovery(environment, accounts, questions, console)
    val announceRecovery = AnnounceRecovery(environment, accounts, questions, console)
}
