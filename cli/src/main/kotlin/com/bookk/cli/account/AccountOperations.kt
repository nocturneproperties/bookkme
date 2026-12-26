package com.bookk.cli.account

import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class AccountOperations(environment: Environment, accounts: Accounts, console: Console) {
    private val questions = OperatorQuestions(console)

    val find = FindAccount(accounts, questions, console)
    val hold = HoldAccount(environment, accounts, questions, console)
    val release = ReleaseAccount(environment, accounts, questions, console)
    val erase = EraseAccount(environment, accounts, questions, console)
    val eraseNow = EraseAccountNow(environment, accounts, questions, console)
    val keep = KeepAccount(environment, accounts, questions, console)
    val openRecovery = OpenRecovery(environment, accounts, questions, console)
    val closeRecovery = CloseRecovery(environment, accounts, questions, console)
    val announceRecovery = AnnounceRecovery(environment, accounts, questions, console)
}
