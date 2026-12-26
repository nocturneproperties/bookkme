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
    operatorPlace: Place,
) : OperationsServer {
    private val localPlace = operatorPlace.copy(environment = operatorPlace.environment - REMOTE_DOCKER)

    override fun requireReady() {
        val procedures = deployment.unpacked { it.resolve(OperationsProgram.PROCEDURES).readText() }
        programs.send(rootClient(), procedures, localPlace)
            ?: throw CommandRefused("The dev database couldn't be prepared. Has the server started on it yet?")
    }

    override fun requireChangesAllowed() {
    }

    override fun send(request: String, fields: Map<String, String>): Map<String, String> {
        val answer = deployment.unpacked { folder -> runProgram(folder, request, fields) }
            ?: throw CommandRefused("The dev stack gave no answer.")
        return ServerProtocol.answerOf(answer)
    }

    private fun rootClient(): List<String> {
        val client = listOf("sh", "-c", "mariadb -uroot -p\"\$MARIADB_ROOT_PASSWORD\"")
        return DOCKER + listOf("exec", "--interactive", databaseContainer()) + client
    }

    private fun databaseContainer(): String {
        return containers("--filter", "label=com.docker.compose.service=database").singleOrNull() ?: refuse()
    }

    private fun containers(vararg filters: String): List<String> {
        val command = DOCKER + listOf("ps", "--quiet", "--filter", "label=com.docker.compose.project=dev") + filters
        return programs.read(command, localPlace).orEmpty().lines().filter(String::isNotBlank)
    }

    private fun refuse(): Nothing {
        throw CommandRefused("The dev stack isn't running on this machine. Start it with rollout-monolith.sh.")
    }

    private fun runProgram(folder: Path, request: String, fields: Map<String, String>): String? {
        val keyFile = folder.resolve("index-key")
        keyFile.writeText(indexKey())

        val place = localPlace.copy(environment = localPlace.environment + ("SSH_ORIGINAL_COMMAND" to request))
        return programs.send(programIn(folder, keyFile), ServerProtocol.inputOf(fields), place)
    }

    private fun indexKey(): String {
        val format = "{{range .Config.Env}}{{println .}}{{end}}"
        val inspect = DOCKER + listOf("inspect", "--format", format) + containers()
        val variables = programs.read(inspect, localPlace).orEmpty()
        return ServerProtocol.valuesOf(variables)[INDEX_KEY] ?: refuse()
    }

    private fun programIn(folder: Path, keyFile: Path): List<String> {
        return listOf(
            "python3", "-I", "${folder.resolve(OperationsProgram.PROGRAM)}",
            "--operator", "dev",
            "--level", "infrastructure",
            "--database", operationsClient().joinToString(" "),
            "--index-key", "cat '$keyFile'",
        )
    }

    private fun operationsClient(): List<String> {
        val client = listOf("mariadb", "--user=bookkme_cli", "--sandbox", "--batch", "operations")
        return DOCKER + listOf("exec", "--interactive", "--user", "mysql", databaseContainer()) + client
    }

    private companion object {
        const val INDEX_KEY = "APPLICATION_BLIND_INDEX_KEY"
        val DOCKER = listOf("docker", "--context", "default")
        val REMOTE_DOCKER = setOf("DOCKER_HOST", "DOCKER_CONTEXT")
    }
}
