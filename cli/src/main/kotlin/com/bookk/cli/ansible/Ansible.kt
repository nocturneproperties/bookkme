package com.bookk.cli.ansible

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.Path

internal class Ansible(
    private val deployment: EmbeddedDeployment,
    private val operatorFolder: OperatorFolder,
    private val programs: Programs,
    private val environment: Map<String, String>,
) {

    fun <T> preparedWithOperatorFiles(use: (Place) -> T): T {
        operatorFolder.requireVault()

        return prepared { place ->
            operatorFolder.linkInto(place.folder)
            use(place)
        }
    }

    fun <T> prepared(use: (Place) -> T): T {
        requireSupportedVersion()
        requireCollections()

        return deployment.unpacked { use(placeIn(it.resolve("ansible"))) }
    }

    fun python(): String {
        return PYTHON.find(readVersion())?.groupValues?.get(1)
            ?: throw CommandRefused("Can't find the Python that Ansible runs on. $HOW_TO_INSTALL")
    }

    private fun requireSupportedVersion() {
        val installed = VERSION.find(readVersion())
            ?: throw CommandRefused("Can't read the version of the installed Ansible. $HOW_TO_INSTALL")
        val (major, minor) = installed.destructured

        if (KotlinVersion(major.toInt(), minor.toInt()) < OLDEST) {
            val oldest = "${OLDEST.major}.${OLDEST.minor}"
            throw CommandRefused("${installed.value} is too old, bookkme needs $oldest or newer. $HOW_TO_INSTALL")
        }
    }

    private fun readVersion(): String {
        return programs.read(listOf("ansible-playbook", "--version"))
            ?: throw CommandRefused("Ansible isn't installed. $HOW_TO_INSTALL")
    }

    private fun requireCollections() {
        val installed = programs.read(listOf("ansible-galaxy", "collection", "list", "--format", "json")).orEmpty()
        val missing = COLLECTIONS.filterNot { "\"$it\"" in installed }

        if (missing.isNotEmpty()) {
            throw CommandRefused("Ansible misses the collections ${missing.joinToString()}. $HOW_TO_INSTALL")
        }
    }

    private fun placeIn(folder: Path): Place {
        val withoutLocalSettings = environment.filterKeys { !it.startsWith("ANSIBLE_") || it == VAULT_PASSWORD }
        return Place(folder, withoutLocalSettings + ("ANSIBLE_CONFIG" to "$folder/ansible.cfg"))
    }

    companion object {
        val COLLECTIONS = listOf("ansible.posix", "community.docker", "community.general")
        private val OLDEST = KotlinVersion(2, 21)
        private val VERSION = Regex("""core (\d+)\.(\d+)[.\w]*""")
        private val PYTHON = Regex("""python version = .*\((/.+)\)""")
        private const val HOW_TO_INSTALL = "Install the full package with 'brew install ansible' or " +
            "'pipx install --include-deps ansible'."
        private const val VAULT_PASSWORD = "ANSIBLE_VAULT_PASSWORD"
    }
}
