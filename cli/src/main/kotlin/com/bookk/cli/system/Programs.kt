package com.bookk.cli.system

internal interface Programs {
    fun read(command: List<String>, place: Place? = null): String?

    fun readQuietly(command: List<String>, place: Place): String?

    fun send(command: List<String>, input: String, place: Place): String?

    fun run(command: List<String>, place: Place): Int

    fun pipe(commands: List<List<String>>, place: Place): Boolean
}
