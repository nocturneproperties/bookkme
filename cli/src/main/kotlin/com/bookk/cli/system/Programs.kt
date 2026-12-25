package com.bookk.cli.system

internal interface Programs {
    fun read(command: List<String>, place: Place? = null): String?

    fun run(command: List<String>, place: Place): Int

    fun pipe(commands: List<List<String>>, place: Place): Boolean
}
