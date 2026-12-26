package com.bookk.cli.backup

import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.Path
import kotlin.io.path.absolutePathString

internal class RestoreScript(
    private val build: CliBuild,
    private val ansible: Ansible,
    private val programs: Programs,
) {

    fun drill(until: String?, keysSource: (Place) -> String): Int {
        return run("drill", until) { place -> listOf("--keys-from", keysSource(place)) }
    }

    fun rehearse(until: String?, server: (Place) -> Path): Int {
        return run("rehearse", until) { place -> listOf("--migrations-from", server(place).absolutePathString()) }
    }

    private fun run(action: String, until: String?, options: (Place) -> List<String>): Int {
        build.requireRelease()

        val script = listOf("bash", "scripts/backup-restore.sh", action, "backups")
        val moment = if (until == null) emptyList() else listOf("--until", until)
        return ansible.preparedWithOperatorFiles { place ->
            programs.run(script + options(place) + moment, place)
        }
    }
}
