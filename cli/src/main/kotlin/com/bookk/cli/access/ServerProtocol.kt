package com.bookk.cli.access

import com.bookk.cli.CommandRefused

internal object ServerProtocol {
    private const val REFUSED = "refused"

    fun inputOf(fields: Map<String, String>): String {
        if (fields.values.any { value -> value.any(Char::isISOControl) }) {
            throw CommandRefused("The answer has characters that can't be sent. Nothing was changed.")
        }
        return fields.entries.joinToString("") { (name, value) -> "$name=$value\n" }
    }

    fun answerOf(text: String): Map<String, String> {
        val values = valuesOf(text)
        values[REFUSED]?.let { throw CommandRefused(it) }
        return values
    }

    fun valuesOf(text: String): Map<String, String> {
        return text.lines()
            .filter { "=" in it }
            .associate { it.substringBefore("=") to it.substringAfter("=") }
    }
}
