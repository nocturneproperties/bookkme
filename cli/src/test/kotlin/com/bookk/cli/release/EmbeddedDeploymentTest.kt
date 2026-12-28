package com.bookk.cli.release

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.exists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.io.path.walk

internal class EmbeddedDeploymentTest {

    private class SutFixture {
        val repository: Path = Path.of("..").toRealPath()
        val sut = EmbeddedDeployment()

        fun repositoryFiles(): Map<String, String> {
            val process = ProcessBuilder(
                listOf("git", "ls-files", "--cached", "--others", "--exclude-standard", "--") +
                    listOf("cli/deployment/ansible", "cli/deployment/prod"),
            ).directory(repository.toFile()).start()
            return process.inputStream.bufferedReader().readLines()
                .map(repository::resolve)
                .filter { it.exists() }
                .associate { file ->
                    val mode = if (Files.isExecutable(file)) "rwxr-xr-x" else "rw-r--r--"
                    file.relativeTo(repository.resolve("cli/deployment")).toString() to mode
                }
        }
    }

    @Test
    fun `should write exactly the files and modes of the repository`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val expected = fixture.repositoryFiles()

        whenn()
        val written = fixture.sut.unpacked { folder ->
            folder.walk().filter { it.isRegularFile() }.associate { file ->
                file.relativeTo(folder).toString() to PosixFilePermissions.toString(file.getPosixFilePermissions())
            }
        }

        then()
        assertTrue("prod/monitoring/alertmanager/.gitignore" in written)
        assertEquals(expected.toSortedMap(), written.toSortedMap())
    }

    @Test
    fun `should write the content unchanged`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val original = fixture.repository.resolve("cli/deployment/ansible/playbooks/site.yml").readText()

        whenn()
        val written = fixture.sut.unpacked { it.resolve("ansible/playbooks/site.yml").readText() }

        then()
        assertEquals(original, written)
    }

    @Test
    fun `should embed the compose files of every stack in the inventory`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stack = Regex("""source: (\S+)\n\s+compose: \[(\S+)]""")

        whenn()
        val composeFiles = fixture.sut.unpacked { folder ->
            stack.findAll(folder.resolve("ansible/inventory/group_vars/all/main.yml").readText())
                .map { it.groupValues }
                .associate { (_, source, file) -> "$source/$file" to folder.resolve(source).resolve(file).exists() }
        }

        then()
        assertEquals(true, composeFiles["prod/adminpanel/admin-compose.yml"])
        assertEquals(emptyList<String>(), composeFiles.filterValues { !it }.keys.toList())
    }

    @Test
    fun `should embed no secrets, server addresses or operator keys`() = runUnitTest {
        given()
        val secret =
            Regex("""^[$]ANSIBLE_VAULT;|-----BEGIN [A-Z ]*PRIVATE KEY|^ssh-(rsa|ed25519) AAAA""", RegexOption.MULTILINE)
        val address = Regex("""\b\d{1,3}(\.\d{1,3}){3}\b""")
        val harmless = Regex("""(0|10|127|172\.16|203\.0\.113|1\.1\.1|8\.8)\..*""")
        val fixture = SutFixture()

        whenn()
        val findings = fixture.sut.unpacked { folder ->
            folder.walk().filter { it.isRegularFile() }.flatMap { file ->
                val name = file.relativeTo(folder).toString()
                val text = file.readText()
                val addresses = if (name.endsWith("cloudflare-real-ip.conf")) emptySequence() else address.findAll(text)
                secret.findAll(text).map { "$name holds a secret" } +
                    addresses.map { it.value }.filterNot(harmless::matches).map { "$name holds the address $it" }
            }.toList()
        }
        val private = fixture.sut.unpacked { folder ->
            listOf("ansible/inventory/group_vars/all/vault.yml", "prod/keys", "ansible/backups", "ansible/vpn-clients")
                .filter { folder.resolve(it).exists() }
        }

        then()
        assertEquals(emptyList<String>(), findings)
        assertEquals(emptyList<String>(), private)
    }

    @Test
    fun `should use a fresh folder only the operator can read and remove it afterwards`() = runUnitTest {
        given()
        val sut = SutFixture().sut

        whenn()
        val (first, permissions) = sut.unpacked { it to it.getPosixFilePermissions() }
        val second = sut.unpacked { it }

        then()
        assertEquals(PosixFilePermissions.fromString("rwx------"), permissions)
        assertNotEquals(first, second)
        assertFalse(first.exists())
        assertFalse(second.exists())
    }

    @Test
    fun `should remove the folder but not what it links to when the run fails`() = runUnitTest {
        given()
        val vault = Files.createTempFile("vault", ".yml")
        var folder: Path? = null

        whenn()
        val result = runCatching {
            SutFixture().sut.unpacked {
                folder = it
                Files.createSymbolicLink(it.resolve("vault.yml"), vault)
                error("the run failed")
            }
        }

        then()
        assertTrue(result.isFailure)
        assertFalse(requireNotNull(folder).exists())
        assertTrue(vault.exists())
    }
}
