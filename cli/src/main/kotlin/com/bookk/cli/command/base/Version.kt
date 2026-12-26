package com.bookk.cli.command.base

internal object Version {
    const val EXPECTED = "a version, such as 1.2.3"
    private val PATTERN = Regex("""\w[\w.-]{0,127}""")

    fun isValid(version: String): Boolean {
        return PATTERN.matches(version)
    }
}
