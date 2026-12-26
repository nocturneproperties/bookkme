package com.bookk.cli.access

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class DevStack(
    private val deployment: EmbeddedDeployment,
    private val programs: Programs,
    place: Place,
) : OperationsServer {
    private val place = place.copy(environment = place.environment - REMOTE_DOCKER)

    override fun requireReady() {
        val client = listOf("sh", "-c", "mariadb -uroot -p\"\$MARIADB_ROOT_PASSWORD\"")
        val install = DOCKER + listOf("exec", "--interactive", databaseContainer()) + client
        val procedures = deployment.unpacked { it.resolve(PROCEDURES).readText() }
        programs.send(install, procedures, place)
            ?: throw CommandRefused("The dev database couldn't be prepared. Has the server started on it yet?")
    }

    override fun requireChangesAllowed() {
    }

    override fun send(request: String, fields: Map<String, String>): Map<String, String> {
        val text = deployment.unpacked { folder ->
            val answering = place.copy(environment = place.environment + ("SSH_ORIGINAL_COMMAND" to request))
            programs.send(programIn(folder), ServerAnswer.inputOf(fields), answering)
        }
        return ServerAnswer.read(text ?: throw CommandRefused("The dev stack gave no answer."))
    }

    private fun programIn(folder: Path): List<String> {
        val key = folder.resolve("index-key").apply { writeText(indexKey()) }
        return listOf(
            "python3", "-I", "${folder.resolve(SERVER_PROGRAM)}",
            "--operator", "dev",
            "--level", "infrastructure",
            "--database", (databaseClient() + listOf("mariadb") + CLIENT_OPTIONS).joinToString(" "),
            "--index-key", "cat '$key'",
        )
    }

    private fun databaseClient(): List<String> {
        return DOCKER + listOf("exec", "--interactive", "--user", "mysql", databaseContainer())
    }

    private fun databaseContainer(): String {
        return containers("--filter", "label=com.docker.compose.service=database").singleOrNull() ?: refuse()
    }

    private fun indexKey(): String {
        val format = "{{range .Config.Env}}{{println .}}{{end}}"
        val variables = programs.read(DOCKER + listOf("inspect", "--format", format) + containers(), place).orEmpty()
        return ServerAnswer.valuesOf(variables)[INDEX_KEY] ?: refuse()
    }

    private fun containers(vararg filters: String): List<String> {
        val command = DOCKER + listOf("ps", "--quiet", "--filter", "label=com.docker.compose.project=dev") + filters
        return programs.read(command, place).orEmpty().lines().filter(String::isNotBlank)
    }

    private fun refuse(): Nothing {
        throw CommandRefused("The dev stack isn't running on this machine. Start it with rollout-monolith.sh.")
    }

    private companion object {
        const val SERVER_PROGRAM = "ansible/roles/ssh_access/files/bookkme-operations.py"
        const val PROCEDURES = "ansible/roles/ssh_access/files/operations.sql"
        const val INDEX_KEY = "APPLICATION_BLIND_INDEX_KEY"
        val DOCKER = listOf("docker", "--context", "default")
        val CLIENT_OPTIONS = listOf("--user=bookkme_cli", "--sandbox", "--batch", "operations")
        val REMOTE_DOCKER = setOf("DOCKER_HOST", "DOCKER_CONTEXT")
    }
}
