package com.bookk.cli.command.recovery

import com.bookk.cli.account.OpenRecovery
import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.restrictTo

internal class RecoveryOpenCommand(private val openRecovery: OpenRecovery) : BookkmeCommand(
    name = "open",
    summary = "Let someone who lost every passkey back into their account",
) {
    private val hours by option("--hours").int().restrictTo(1..720).default(48)
        .help("How long recovery stays open, from 1 to 720 hours, 48 by default")
    private val request by requestOption()
    private val check by option("--check").flag().help("Only show the account and what would change")

    override fun run() {
        openRecovery(hours, request, onlyCheck = check)
    }
}
