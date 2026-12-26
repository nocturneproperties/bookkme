package com.bookk.core

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText

internal class SecretFileTest {

    private class SutFixture {
        val folder: Path = Files.createTempDirectory("secrets")
        val environment = mutableMapOf<String, String>()
        val requested = mutableListOf<String>()

        fun read(variable: String): String? {
            return readSecretFile(variable) { name ->
                requested += name
                environment[name]
            }
        }
    }

    @Test
    fun `should read the secret from the file its variable names without the line end`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val file = fixture.folder.resolve("key").apply { writeText("a2V5\n") }
        fixture.environment["APPLICATION_TEST_KEY_FILE"] = "$file"

        whenn()
        val secret = fixture.read("APPLICATION_TEST_KEY")

        then()
        assertEquals("a2V5", secret)
        assertEquals(listOf("APPLICATION_TEST_KEY_FILE"), fixture.requested)
    }

    @Test
    fun `should give nothing when the file doesn't exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.environment["APPLICATION_TEST_KEY_FILE"] = "${fixture.folder.resolve("missing")}"

        whenn()
        val secrets = listOf("APPLICATION_TEST_KEY", "APPLICATION_ANOTHER_TEST_KEY").map(fixture::read)

        then()
        secrets.forEach { assertNull(it) }
    }

    @Test
    fun `should prefer the variable over its file`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val file = fixture.folder.resolve("key").apply { writeText("from file") }
        val onlyFile = mapOf("APPLICATION_TEST_KEY_FILE" to "$file")
        val both = onlyFile + ("APPLICATION_TEST_KEY" to "from variable")

        whenn()
        val secrets = listOf(both, onlyFile).map { readSecret("APPLICATION_TEST_KEY", it::get) }

        then()
        assertEquals(listOf("from variable", "from file"), secrets)
    }

    @Test
    fun `should look for a Docker secret named after the variable by default`() = runUnitTest {
        given()
        val variable = "APPLICATION_BLIND_INDEX_KEY"

        whenn()
        val path = secretFilePath(variable) { null }

        then()
        assertEquals("/run/secrets/blind_index_key", path)
    }
}
