package com.bookk.cli.command.dev

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.dev.ShowStatus

internal class DevStatusCommand(private val showStatus: ShowStatus) : BookkmeCommand(
    name = "status",
    summary = "Show what is running and whether a phone can reach it",
) {
    override fun run() {
        showStatus()
    }
}
