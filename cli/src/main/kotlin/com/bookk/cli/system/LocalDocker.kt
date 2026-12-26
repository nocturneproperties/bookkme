package com.bookk.cli.system

internal class LocalDocker(private val programs: Programs, operatorPlace: Place) {
    val place = operatorPlace.copy(environment = operatorPlace.environment - REMOTE_DOCKER)

    fun read(arguments: List<String>): String? {
        return programs.read(commandOf(arguments), place)
    }

    fun send(arguments: List<String>, input: String): String? {
        return programs.send(commandOf(arguments), input, place)
    }

    fun commandOf(arguments: List<String>): List<String> {
        return DOCKER + arguments
    }

    private companion object {
        val DOCKER = listOf("docker", "--context", "default")
        val REMOTE_DOCKER = setOf("DOCKER_HOST", "DOCKER_CONTEXT")
    }
}
