package com.bookk.cli.system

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
}
