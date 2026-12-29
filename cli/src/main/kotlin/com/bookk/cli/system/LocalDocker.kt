package com.bookk.cli.system

internal class LocalDocker(private val programs: Programs, operatorPlace: Place) {
    val place = operatorPlace.copy(environment = operatorPlace.environment - REMOTE_DOCKER)

    fun listDevContainers(options: List<String>): String? {
        return read(listOf("ps") + ONLY_BOOKKME_DEV + options)
    }

    fun read(arguments: List<String>): String? {
        return programs.read(commandOf(arguments), place)
    }

    fun readQuietly(arguments: List<String>): String? {
        return programs.readQuietly(commandOf(arguments), place)
    }

    fun send(arguments: List<String>, input: String): String? {
        return programs.send(commandOf(arguments), input, place)
    }

    fun commandOf(arguments: List<String>): List<String> {
        return DOCKER + arguments
    }

    private companion object {
        val DOCKER = listOf("docker", "--context", "default")
        val ONLY_BOOKKME_DEV =
            listOf("--filter", "label=com.docker.compose.project=dev", "--filter", "label=com.bookkme.dev=true")
        val REMOTE_DOCKER = setOf("DOCKER_HOST", "DOCKER_CONTEXT")
    }
}
