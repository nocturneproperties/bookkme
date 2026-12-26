package com.bookk.cli.system

import com.bookk.cli.CommandRefused

internal class SystemConsole : Console {
    override fun show(message: String) {
        println(message)
    }

    override fun showError(message: String) {
        System.err.println(message)
    }

    override fun ask(prompt: String): String? {
        print(prompt)
        System.out.flush()
        return readlnOrNull()
    }

    override fun askHidden(prompt: String): String? {
        val terminal = System.console() ?: throw CommandRefused("Run this command in a terminal. Nothing was changed.")
        return terminal.readPassword("%s", prompt)?.concatToString()
    }
}
