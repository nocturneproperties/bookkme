package com.bookk.cli.command

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.ProgramResult

internal abstract class ProgramCommand(name: String, private val summary: String) : CoreCliktCommand(name) {
    override fun help(context: Context): String {
        return summary
    }

    override fun run() {
        val exitCode = runProgram()
        if (exitCode != 0) throw ProgramResult(exitCode)
    }

    protected abstract fun runProgram(): Int
}
