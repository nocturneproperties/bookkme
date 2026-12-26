package com.bookk.cli.command.dev

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.dev.StopStack

internal class DevStopCommand(private val stopStack: StopStack) : BookkmeCommand(
    name = "stop",
    summary = "Stop the whole stack and keep its data",
) {
    override fun run() {
        stopStack()
    }
}
