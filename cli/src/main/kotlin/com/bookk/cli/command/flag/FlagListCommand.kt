package com.bookk.cli.command.flag

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.flag.ListFlags

internal class FlagListCommand(private val listFlags: ListFlags) : BookkmeCommand(
    name = "list",
    summary = "Show every feature flag and whether it is on",
) {
    override fun run() {
        listFlags()
    }
}
