package com.bookk.cli.dev

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.io.path.readText

internal class DevComposeFilesTest {

    @Test
    fun `should label every service of the dev stack so that it can be told from other projects`() = runUnitTest {
        given()
        val files = listOf("environment-compose.yml", "monolith-compose.yml", "microservices-compose.yml")

        whenn()
        val servicesByFile = files.associateWith { servicesIn(Path.of("../deployment/dev", it).readText()) }

        then()
        assertTrue(servicesByFile.values.none { it.isEmpty() })
        val unlabelled = servicesByFile.mapValues { (_, services) -> services.filterValues { LABEL !in it }.keys }
        assertEquals(files.associateWith { emptySet<String>() }, unlabelled)
    }

    private fun servicesIn(composeFile: String): Map<String, String> {
        val services = composeFile.substringAfter("\nservices:\n")
        val names = SERVICE_NAME.findAll(services).map { it.groupValues[1] }.toList()
        return names.zip(services.split(SERVICE_NAME).drop(1)).toMap()
    }

    private companion object {
        const val LABEL = "\n    labels:\n      com.bookkme.dev: \"true\"\n"
        val SERVICE_NAME = Regex("^  ([a-z-]+):$", RegexOption.MULTILINE)
    }
}
