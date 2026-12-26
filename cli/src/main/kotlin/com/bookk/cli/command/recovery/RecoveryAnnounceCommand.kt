package com.bookk.cli.command.recovery

import com.bookk.cli.account.AnnounceRecovery
import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class RecoveryAnnounceCommand(private val announceRecovery: AnnounceRecovery) : BookkmeCommand(
    name = "announce",
    summary = "Tell everyone whose recovery is waiting to update the app, and restart their 7 days",
) {
    private val request by requestOption()
    private val check by option("--check").flag().help("Only show how many people would be told")

    override fun run() {
        announceRecovery(request, onlyCheck = check)
    }
}
