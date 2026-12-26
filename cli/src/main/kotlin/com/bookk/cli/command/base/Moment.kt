package com.bookk.cli.command.base

import java.time.LocalDateTime
import java.time.format.DateTimeParseException

internal object Moment {
    const val EXPECTED = "a moment like 'YYYY-MM-DD HH:MM:SS'"

    fun of(text: String): LocalDateTime? {
        return try {
            LocalDateTime.parse(text.trim().replace(' ', 'T'))
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
