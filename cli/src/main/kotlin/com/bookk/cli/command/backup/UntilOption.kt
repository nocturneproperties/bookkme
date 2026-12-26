package com.bookk.cli.command.backup

import com.bookk.cli.command.base.Moment
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import java.time.format.DateTimeFormatter

private val MOMENT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

internal fun CoreCliktCommand.untilOption() = option("--until")
    .help("Restore up to this moment in UTC, such as '2026-11-02 14:30:00', instead of the latest")
    .convert { Moment.of(it)?.format(MOMENT) ?: fail("$it is not ${Moment.EXPECTED}") }
