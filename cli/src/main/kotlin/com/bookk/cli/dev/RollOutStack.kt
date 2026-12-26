package com.bookk.cli.dev

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.LocalDocker
import com.bookk.cli.system.Programs
import java.nio.file.Path
import kotlin.io.path.exists

internal class RollOutStack(
    private val docker: LocalDocker,
    private val programs: Programs,
    private val startFolder: Path,
) {

    operator fun invoke(asMicroservices: Boolean): Int {
        val scripts = requireCheckout().resolve(SCRIPTS)

        val script = if (asMicroservices) MICROSERVICES else MONOLITH
        return programs.run(listOf("sh", script), docker.place.copy(folder = scripts))
    }

    private fun requireCheckout(): Path {
        val folders = generateSequence(startFolder, Path::getParent)
        return folders.find { it.resolve(SCRIPTS).resolve(MONOLITH).exists() } ?: throw CommandRefused(
            "$startFolder isn't inside a checkout of the BookkMe server, and a rollout builds the images from one. " +
                "Start it in the folder you cloned the repository to. Nothing was changed.",
        )
    }

    private companion object {
        const val SCRIPTS = "deployment/dev"
        const val MONOLITH = "rollout-monolith.sh"
        const val MICROSERVICES = "rollout.sh"
    }
}
