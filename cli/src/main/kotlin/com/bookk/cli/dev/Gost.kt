package com.bookk.cli.dev

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs

internal class Gost(private val programs: Programs, operatorPlace: Place) {
    private val place = operatorPlace.copy(environment = withoutGostSettings(operatorPlace) + QUIET)

    fun requireInstalled() {
        val version = programs.read(listOf("gost", "-V")).orEmpty()
        if (!REFUSES_DEVICES.containsMatchIn(version)) {
            throw CommandRefused(
                "The proxies need gost 3, since older versions can't refuse other devices. Install it with " +
                    "'brew install gost' or from https://github.com/go-gost/gost/releases.",
            )
        }
    }

    fun run(admitted: List<String>): Int {
        val onlyAdmitted = "admission=~${admitted.joinToString(",")}"
        val command = listOf(
            "gost",
            "-L",
            "socks5://:${DevPort.SOCKS5.number}?$onlyAdmitted",
            "-L",
            "http://:${DevPort.HTTP.number}?$onlyAdmitted",
        )
        return programs.run(command, place)
    }

    private fun withoutGostSettings(operatorPlace: Place): Map<String, String> {
        return operatorPlace.environment.filterKeys { !it.startsWith("GOST_") }
    }

    private companion object {
        val REFUSES_DEVICES = Regex("""^gost v?3\.""")
        val QUIET = "GOST_LOGGER_LEVEL" to "fatal"
    }
}
