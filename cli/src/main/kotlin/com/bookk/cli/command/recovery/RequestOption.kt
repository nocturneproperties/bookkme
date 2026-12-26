package com.bookk.cli.command.recovery

import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int

internal fun CoreCliktCommand.requestOption() = option("--request").int()
    .help("The number of the request, asked for when left out")
