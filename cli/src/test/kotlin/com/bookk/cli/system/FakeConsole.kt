package com.bookk.cli.system

internal class FakeConsole(answers: List<String> = emptyList()) : Console {
    private val remainingAnswers = ArrayDeque(answers)
    private val shown = mutableListOf<String>()
    private val refused = mutableListOf<String>()
    val questions = mutableListOf<String>()
    val hiddenQuestions = mutableListOf<String>()

    val output: String get() = shown.joinToString("\n")
    val errors: String get() = refused.joinToString("\n")

    override fun show(message: String) {
        shown += message
    }

    override fun showError(message: String) {
        refused += message
    }

    override fun ask(prompt: String): String? {
        questions += prompt
        return remainingAnswers.removeFirstOrNull()
    }

    override fun askHidden(prompt: String): String? {
        hiddenQuestions += prompt
        return remainingAnswers.removeFirstOrNull()
    }
}
