package com.bookk.cli.command.base

import com.bookk.cli.ExitCode
import com.github.ajalt.clikt.core.ProgramResult

internal abstract class ProgramCommand(name: String, summary: String) : BookkmeCommand(name, summary) {
    override fun run() {
        val exitCode = runProgram()
        if (exitCode != ExitCode.SUCCESS) throw ProgramResult(exitCode)
    }

    protected abstract fun runProgram(): Int
}
