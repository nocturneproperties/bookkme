package com.bookk.cli.release

import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs

internal class UpdateCli(private val programs: Programs, private val operatorPlace: Place) {

    operator fun invoke(version: String?): Int {
        val script = listOf("bash", "-c", installScript(), "bookkme")
        return programs.run(script + listOfNotNull(version), operatorPlace)
    }

    private fun installScript(): String {
        val script = requireNotNull(javaClass.getResourceAsStream(INSTALL_SCRIPT)) { "$INSTALL_SCRIPT is not embedded" }
        return script.bufferedReader().use { it.readText() }
    }

    companion object {
        const val COMMAND = "bookkme update"
        private const val INSTALL_SCRIPT = "/install.sh"

        fun commandFor(version: String): String {
            return "$COMMAND $version"
        }
    }
}
