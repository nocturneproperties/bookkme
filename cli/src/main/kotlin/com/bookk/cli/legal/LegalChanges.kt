package com.bookk.cli.legal

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.Console

internal class LegalChanges(private val texts: Map<PageLanguage, String>) {

    fun describe(): String {
        return texts.entries.joinToString("\n", prefix = "\n  The notice says what changed:\n", postfix = "\n") {
            "    ${it.key.title.padEnd(LANGUAGE_WIDTH)} ${it.value}"
        }
    }

    fun fields(): Map<String, String> {
        return texts.mapKeys { "change_${it.key.code}" }
    }

    companion object {
        private const val MAX_LENGTH = 400
        private const val LANGUAGE_WIDTH = 9

        fun askedFrom(console: Console): LegalChanges {
            console.show("  Say what changed, in one line of at most $MAX_LENGTH characters for each language.")
            return LegalChanges(PageLanguage.entries.associateWith { askIn(it, console) })
        }

        private fun askIn(language: PageLanguage, console: Console): String {
            val text = console.ask("  ${language.title.padEnd(LANGUAGE_WIDTH)} ")?.trim().orEmpty()
            if (text.isEmpty() || text.length > MAX_LENGTH || text.any(Char::isISOControl)) {
                throw CommandRefused(
                    "The notice needs what changed in ${language.title}, in one line of at most $MAX_LENGTH " +
                        "characters. Nobody was marked for the notice.",
                )
            }
            return text
        }
    }
}
