package com.bookk.cli.command.backup

import com.bookk.cli.backup.Backups
import com.bookk.cli.command.ProgramCommand

internal class BackupDrill(private val backups: Backups) : ProgramCommand(
    name = "drill",
    summary = "Restore the fetched backups into a throwaway database on this machine",
) {
    private val until by untilOption()

    override fun runProgram(): Int {
        return backups.drill(until)
    }
}
