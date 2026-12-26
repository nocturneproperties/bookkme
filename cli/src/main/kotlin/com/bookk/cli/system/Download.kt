package com.bookk.cli.system

internal class Download private constructor(val status: String, val text: String) {
    val isFound: Boolean = status == "200"
    val isMissing: Boolean = status == "404"

    companion object {
        private val CURL = listOf("curl", "--disable", "--silent", "--show-error", "--location", "--proto", "=https") +
            listOf("--connect-timeout", "15", "--max-time", "120", "--write-out", "\\n%{http_code}")

        fun read(url: String, programs: Programs, options: List<String> = emptyList()): Download? {
            return programs.read(CURL + options + url)?.let(::of)
        }

        fun save(url: String, file: String, programs: Programs, place: Place): Download? {
            return programs.read(CURL + listOf("--output", file, url), place)?.let(::of)
        }

        private fun of(answer: String): Download {
            return Download(status = answer.substringAfterLast("\n"), text = answer.substringBeforeLast("\n"))
        }
    }
}
