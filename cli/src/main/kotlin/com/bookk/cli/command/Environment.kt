package com.bookk.cli.command

internal enum class Environment(val word: String, val title: String) {
    PROD(word = "prod", title = "PRODUCTION"),
    DEV(word = "dev", title = "DEV"),
    ;

    companion object {
        fun of(word: String?): Environment? {
            return entries.find { it.word == word }
        }
    }
}
