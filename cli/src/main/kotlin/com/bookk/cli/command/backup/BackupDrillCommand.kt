package com.bookk.cli.command.backup

import com.bookk.cli.backup.DrillBackups
import com.bookk.cli.command.base.ProgramCommand

internal class BackupDrillCommand(private val drillBackups: DrillBackups) : ProgramCommand(
    name = "drill",
    summary = "Restore the fetched backups into a throwaway database on this machine",
) {
    private val until by untilOption()

    override fun runProgram(): Int {
        return drillBackups(until)
    }
}
