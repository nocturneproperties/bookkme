package com.bookk.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.exists
import kotlin.io.path.readText

internal class EmbeddedDeploymentTest {

    @Test
    fun `should write the embedded playbook unchanged`() {
        val source = Path.of("src/main/deployment/playbooks/graalvm-test.yml")

        val written = EmbeddedDeployment().unpacked { it.resolve("playbooks/graalvm-test.yml").readText() }

        assertEquals(source.readText(), written)
    }

    @Test
    fun `should write to a folder only the operator can read`() {
        val permissions = EmbeddedDeployment().unpacked { Files.getPosixFilePermissions(it) }

        assertEquals(PosixFilePermissions.fromString("rwx------"), permissions)
    }

    @Test
    fun `should use a fresh folder for each run and remove it afterwards`() {
        val first = EmbeddedDeployment().unpacked { it }
        val second = EmbeddedDeployment().unpacked { it }

        assertNotEquals(first, second)
        assertFalse(first.exists())
        assertFalse(second.exists())
    }

    @Test
    fun `should remove the folder when the run fails`() {
        var folder: Path? = null

        val result = runCatching {
            EmbeddedDeployment().unpacked {
                folder = it
                error("the run failed")
            }
        }

        assertTrue(result.isFailure)
        assertFalse(requireNotNull(folder).exists())
    }
}
