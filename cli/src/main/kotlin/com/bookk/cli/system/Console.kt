package com.bookk.cli.system

import com.bookk.cli.CommandRefused

internal interface Console {
    fun show(message: String)

    fun showError(message: String)

    fun ask(prompt: String): String?

    fun askHidden(prompt: String): String?

    fun confirm(question: String): Boolean {
        return ask("$question [y/N] ")?.trim()?.lowercase() in setOf("y", "yes")
    }

    fun requireConfirmation(question: String) {
        if (!confirm(question)) throw CommandRefused("Nothing was changed.")
    }

    fun requireTyped(prompt: String, expected: String, refusal: String) {
        if (!confirmTyped(prompt, expected)) throw CommandRefused(refusal)
    }

    fun confirmTyped(prompt: String, expected: String): Boolean {
        return ask(prompt)?.trim().equals(expected, ignoreCase = true)
    }
}
