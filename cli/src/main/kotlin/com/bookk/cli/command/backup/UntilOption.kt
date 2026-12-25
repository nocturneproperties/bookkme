package com.bookk.cli.command.backup

import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private val MOMENT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

internal fun CoreCliktCommand.untilOption() = option("--until")
    .help("Restore up to this moment in UTC, such as '2026-11-02 14:30:00', instead of the latest")
    .convert { momentOf(it) ?: fail("$it is not a moment like 'YYYY-MM-DD HH:MM:SS'") }

private fun momentOf(text: String): String? {
    return try {
        LocalDateTime.parse(text.trim().replace(' ', 'T')).format(MOMENT)
    } catch (_: DateTimeParseException) {
        null
    }
}
