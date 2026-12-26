package com.bookk.cli.command.recovery

import com.bookk.cli.account.CloseRecovery
import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class RecoveryCloseCommand(private val closeRecovery: CloseRecovery) : BookkmeCommand(
    name = "close",
    summary = "Close account recovery before its time runs out",
) {
    private val request by requestOption()
    private val check by option("--check").flag().help("Only show the account and what would change")

    override fun run() {
        closeRecovery(request, onlyCheck = check)
    }
}
