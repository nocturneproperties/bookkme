package com.bookk.cli.system

internal interface Console {
    fun show(message: String)

    fun showError(message: String)

    fun ask(prompt: String): String?

    fun confirm(question: String): Boolean {
        return ask("$question [y/N] ")?.trim()?.lowercase() in setOf("y", "yes")
    }
}
