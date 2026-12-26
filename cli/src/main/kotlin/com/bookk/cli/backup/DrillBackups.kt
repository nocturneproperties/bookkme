package com.bookk.cli.backup

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs

internal class DrillBackups(
    private val restoreScript: RestoreScript,
    private val programs: Programs,
) {

    operator fun invoke(until: String?): Int {
        return restoreScript.drill(until, ::keysSource)
    }

    private fun keysSource(place: Place): String {
        return programs.read(listOf("bash", "scripts/backup-keys-source.sh"), place)?.trim()
            ?: throw CommandRefused("Can't find the server that keeps the key backups.")
    }
}
