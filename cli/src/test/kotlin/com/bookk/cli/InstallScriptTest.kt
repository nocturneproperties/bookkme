package com.bookk.cli

import com.bookk.cli.release.UpdateCli
import com.bookk.cli.system.Place
import com.bookk.cli.system.SystemPrograms
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class InstallScriptTest {

    private class SutFixture {
        val home: Path = Files.createTempDirectory("home")
        val installed: Path = home.resolve(".local/bin/bookkme")
        val attestationArguments: Path = home.resolve("attestation-arguments")
        private val releases = home.resolve("releases").createDirectories()
        private val programs = home.resolve("programs").createDirectories()

        init {
            program("uname", "[ \"\$1\" = -s ] && echo Darwin || echo arm64")
            program("gh", FAKE_GH)
        }

        fun release(version: String, checksumOf: String = "bookkme $version", attested: Boolean = true) {
            val folder = releases.resolve("bookkme-cli/$version").createDirectories()
            folder.resolve("bookkme-macos-arm64").writeText("bookkme $version")
            folder.resolve("SHA256SUMS").writeText("${sha256(checksumOf)}  bookkme-macos-arm64\n")
            if (attested) folder.resolve("attested").writeText("")
        }

        fun program(name: String, script: String) {
            val file = programs.resolve(name)
            file.writeText("#!/bin/bash\n$script\n")
            file.toFile().setExecutable(true)
        }

        fun update(version: String? = null): Int {
            val place = Place(home, environmentWith("$programs:/usr/bin:/bin"))
            return UpdateCli(SystemPrograms(), place).invoke(version)
        }

        fun install(vararg arguments: String, path: String = "$programs:/usr/bin:/bin"): Result {
            val builder = ProcessBuilder(listOf("/bin/bash", "install.sh") + arguments).redirectErrorStream(true)
            builder.environment().clear()
            builder.environment().putAll(environmentWith(path))
            val process = builder.start()
            val output = process.inputStream.bufferedReader().readText()
            return Result(exitCode = process.waitFor(), output = output)
        }

        private fun environmentWith(path: String): Map<String, String> {
            return mapOf("HOME" to "$home", "PATH" to path, "RELEASES" to "$releases")
        }

        private fun sha256(text: String): String {
            return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).toHexString()
        }

        data class Result(val exitCode: Int, val output: String)

        private companion object {
            val FAKE_GH = """
                case "${'$'}1 ${'$'}2" in
                  "auth status") exit 0 ;;
                  "api --paginate") echo monolith/9.9.9; cd "${'$'}RELEASES" && find bookkme-cli/* -maxdepth 0 2>/dev/null; true ;;
                  "release download") cp "${'$'}RELEASES/${'$'}3"/* "${'$'}7" ;;
                  "attestation verify") echo "${'$'}*" > "${'$'}HOME/attestation-arguments"; [ -e "${'$'}(dirname "${'$'}3")/attested" ] ;;
                esac
            """.trimIndent()
        }
    }

    @Test
    fun `should install the newest version and ignore server releases`() = runUnitTest {
        given()
        val fixture = SutFixture()
        listOf("0.2.0", "0.10.0", "0.9.0").forEach { fixture.release(it) }

        whenn()
        val result = fixture.install()

        then()
        assertEquals(0, result.exitCode, result.output)
        assertEquals("bookkme 0.10.0", fixture.installed.readText())
        assertTrue(Files.isExecutable(fixture.installed))
    }

    @Test
    fun `should go back to a given version and leave the vault and backups alone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        listOf("0.1.0", "0.2.0").forEach { fixture.release(it) }
        val vault = fixture.home.resolve(".bookkme").createDirectories().resolve("vault.yml")
        vault.writeText("vault")
        val backup = fixture.home.resolve(".bookkme/backups").createDirectories().resolve("dump")
        backup.writeText("backup")

        whenn()
        val update = fixture.install()
        val downgrade = fixture.install("0.1.0")

        then()
        assertEquals(listOf(0, 0), listOf(update.exitCode, downgrade.exitCode))
        assertEquals("bookkme 0.1.0", fixture.installed.readText())
        assertEquals("vault", vault.readText())
        assertEquals("backup", backup.readText())
    }

    @Test
    fun `should update itself to the newest version or go back to a given one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        listOf("0.1.0", "0.2.0").forEach { fixture.release(it) }

        whenn()
        val installed = listOf(null, "0.1.0").map { version ->
            val exitCode = fixture.update(version)
            exitCode to fixture.installed.readText()
        }

        then()
        assertEquals(listOf(0 to "bookkme 0.2.0", 0 to "bookkme 0.1.0"), installed)
    }

    @Test
    fun `should fail and stay as it is when the update can't be verified`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.release("0.1.0")
        fixture.release("0.2.0", attested = false)
        fixture.update("0.1.0")

        whenn()
        val exitCode = fixture.update()

        then()
        assertEquals(1, exitCode)
        assertEquals("bookkme 0.1.0", fixture.installed.readText())
    }

    @Test
    fun `should only accept a binary the publish workflow built from the version's tag`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.release("0.1.0")

        whenn()
        fixture.install("0.1.0")

        then()
        val arguments = fixture.attestationArguments.readText()
        val workflow = "nocturneproperties/bookkme/.github/workflows/cli-publish.yml"
        assertTrue("--signer-workflow $workflow" in arguments)
        assertTrue("--source-ref refs/tags/bookkme-cli/0.1.0" in arguments)
    }

    @Test
    fun `should keep the installed version when the checksum is wrong`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.release("0.1.0")
        fixture.release("0.2.0", checksumOf = "something else")

        whenn()
        fixture.install("0.1.0")
        val result = fixture.install("0.2.0")

        then()
        assertEquals(1, result.exitCode)
        assertTrue("checksum" in result.output)
        assertEquals("bookkme 0.1.0", fixture.installed.readText())
    }

    @Test
    fun `should keep the installed version when the attestation is missing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.release("0.1.0")
        fixture.release("0.2.0", attested = false)

        whenn()
        fixture.install("0.1.0")
        val result = fixture.install("0.2.0")

        then()
        assertEquals(1, result.exitCode)
        assertTrue("publish workflow" in result.output)
        assertEquals("bookkme 0.1.0", fixture.installed.readText())
    }

    @Test
    fun `should stop instead of skipping the attestation when gh is missing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.release("0.1.0")

        whenn()
        val result = fixture.install("0.1.0", path = "${fixture.home}")

        then()
        assertEquals(1, result.exitCode)
        assertTrue("gh tool is missing" in result.output)
        assertFalse(fixture.installed.exists())
    }

    @Test
    fun `should refuse a machine without a build`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.release("0.1.0")
        fixture.program("uname", "[ \"\$1\" = -s ] && echo Darwin || echo x86_64")

        whenn()
        val result = fixture.install("0.1.0")

        then()
        assertEquals(1, result.exitCode)
        assertTrue("no build for Darwin on x86_64" in result.output)
        assertFalse(fixture.installed.exists())
    }

    @Test
    fun `should say when nothing was released yet`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.install()

        then()
        assertEquals(1, result.exitCode)
        assertTrue("there is no release yet" in result.output)
    }

    @Test
    fun `should say when the releases can't be read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.program("gh", "[ \"\$1\" = auth ]")

        whenn()
        val result = fixture.install()

        then()
        assertEquals(1, result.exitCode)
        assertTrue("can't read the list of releases" in result.output)
    }

    @Test
    fun `should refuse something that is not a version`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.install("../monolith/0.24.0")

        then()
        assertEquals(1, result.exitCode)
        assertFalse(fixture.installed.exists())
    }
}
