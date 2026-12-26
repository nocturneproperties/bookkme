package com.bookk.cli.command.dev

import com.bookk.cli.dev.DevOperations
import com.github.ajalt.clikt.core.CoreCliktCommand

internal fun devCommands(dev: DevOperations): List<CoreCliktCommand> {
    return listOf(
        DevRolloutCommand(dev.rollOut),
        DevStopCommand(dev.stop),
        DevStatusCommand(dev.showStatus),
        DevProxyCommand(dev.runProxies),
    )
}
