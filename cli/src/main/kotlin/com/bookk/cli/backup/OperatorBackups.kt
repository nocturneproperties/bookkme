package com.bookk.cli.backup

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.server.ServerReleases
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.Path
import kotlin.io.path.absolutePathString

internal class OperatorBackups(
    private val build: CliBuild,
    private val operatorFolder: OperatorFolder,
    private val ansible: Ansible,
    private val serverReleases: ServerReleases,
    private val programs: Programs,
) : Backups {

    override fun drill(until: String?): Int {
        return withBackups { place ->
            restore("drill", listOf("--keys-from", keysSource(place)), until, place)
        }
    }

    override fun rehearseVersion(version: String, until: String?): Int {
        return withBackups { place ->
            serverReleases.requireSupported(version)
            rehearse(serverReleases.unpack(version, place), until, place)
        }
    }

    override fun rehearseCheckout(checkout: Path, until: String?): Int {
        return withBackups { place -> rehearse(checkout, until, place) }
    }

    private fun withBackups(use: (Place) -> Int): Int {
        build.requireRelease()
        operatorFolder.requireVault()

        return ansible.prepared { place ->
            operatorFolder.linkInto(place.folder)
            use(place)
        }
    }

    private fun keysSource(place: Place): String {
        return programs.read(listOf("bash", "scripts/backup-keys-source.sh"), place)?.trim()
            ?: throw CommandRefused("Can't find the server that keeps the key backups.")
    }

    private fun rehearse(server: Path, until: String?, place: Place): Int {
        return restore("rehearse", listOf("--migrations-from", server.absolutePathString()), until, place)
    }

    private fun restore(action: String, options: List<String>, until: String?, place: Place): Int {
        val moment = if (until == null) emptyList() else listOf("--until", until)
        return programs.run(listOf("bash", "scripts/backup-restore.sh", action, "backups") + options + moment, place)
    }
}
