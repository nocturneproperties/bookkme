package com.bookk.cli.vault

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.ansible.installAnsible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.system.FakeConsole
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Programs
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.isSymbolicLink
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class OperatorVaultTest {

    private class SutFixture(answers: List<String> = listOf("y"), isRelease: Boolean = true) {
        val home: Path = Files.createTempDirectory("home")
        val operatorFolder = OperatorFolder(home)
        val existing: Path = home.resolve("checkout").createDirectories().resolve("vault.yml")
        val console = FakeConsole(answers)
        val programs = mockk<Programs>()
        val sut = OperatorVault(
            build = CliBuild(version = "1.2.3", isRelease = isRelease),
            operatorFolder = operatorFolder,
            ansible = Ansible(EmbeddedDeployment(), programs, environment = mapOf("EDITOR" to "vi")),
            programs = programs,
            console = console,
        )

        init {
            programs.installAnsible()
        }

        fun passwordOpensVaults(opens: Boolean) {
            every { programs.read(match { it.take(2) == listOf("ansible-vault", "view") }, any()) } returns
                "vault_hosts: {}".takeIf { opens }
        }

        fun generating(succeeds: Boolean, commands: MutableList<List<String>> = mutableListOf()) {
            every { programs.pipe(any(), any()) } answers {
                commands += firstArg<List<List<String>>>()
                Path(commands.last().last()).writeText("a new vault")
                succeeds
            }
        }

        fun operatorFiles(): List<String> {
            return if (home.resolve(".bookkme").exists()) {
                home.resolve(".bookkme").listDirectoryEntries().map { it.name }
            } else {
                emptyList()
            }
        }

        fun saveVault() {
            operatorFolder.vault.parent.createDirectories()
            operatorFolder.vault.writeText("the installed vault")
        }
    }

    @Test
    fun `should generate an encrypted vault without writing the secrets to disk`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val commands = mutableListOf<List<String>>()
        fixture.generating(succeeds = true, commands)
        fixture.passwordOpensVaults(true)

        whenn()
        fixture.sut.create(existing = null)

        then()
        val (generate, encrypt) = commands
        assertEquals(listOf("/ansible/python", "scripts/import-secrets.py"), generate)
        assertEquals(listOf("ansible-vault", "encrypt", "--output"), encrypt.dropLast(1))
        assertEquals("a new vault", fixture.operatorFolder.vault.readText())
        assertEquals(listOf("vault.yml"), fixture.operatorFiles())
        assertEquals(
            PosixFilePermissions.fromString("rw-------"),
            fixture.operatorFolder.vault.getPosixFilePermissions(),
        )
        assertEquals(
            PosixFilePermissions.fromString("rwx------"),
            fixture.operatorFolder.vault.parent.getPosixFilePermissions(),
        )
    }

    @Test
    fun `should warn that new keys can't open existing data before generating them`() = runUnitTest {
        given()
        val fixture = SutFixture(answers = listOf("n"))

        whenn()
        val result = runCatching { fixture.sut.create(existing = null) }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertTrue("--from" in fixture.console.output)
        assertTrue("PRODUCTION" in fixture.console.questions.single())
        assertEquals(emptyList<String>(), fixture.operatorFiles())
        verify(exactly = 0) { fixture.programs.pipe(any(), any()) }
    }

    @Test
    fun `should leave nothing behind when generating fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.generating(succeeds = false)

        whenn()
        val result = runCatching { fixture.sut.create(existing = null) }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertEquals(emptyList<String>(), fixture.operatorFiles())
    }

    @Test
    fun `should take over an existing vault and leave a link in its place`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.existing.writeText("the production vault")
        fixture.passwordOpensVaults(true)

        whenn()
        fixture.sut.create(fixture.existing)

        then()
        assertEquals("the production vault", fixture.operatorFolder.vault.readText())
        assertFalse(fixture.operatorFolder.vault.isSymbolicLink())
        assertTrue(fixture.existing.isSymbolicLink())
        assertEquals(fixture.operatorFolder.vault.toRealPath(), fixture.existing.toRealPath())
        assertEquals(listOf("vault.yml"), fixture.existing.parent.listDirectoryEntries().map { it.name })
        verify(exactly = 0) { fixture.programs.pipe(any(), any()) }
    }

    @Test
    fun `should not touch an existing vault the password doesn't open`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.existing.writeText("the production vault")
        fixture.passwordOpensVaults(false)

        whenn()
        val result = runCatching { fixture.sut.create(fixture.existing) }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertFalse(fixture.existing.isSymbolicLink())
        assertEquals("the production vault", fixture.existing.readText())
        assertEquals(emptyList<String>(), fixture.operatorFiles())
    }

    @Test
    fun `should not take over a vault without a confirmation`() = runUnitTest {
        given()
        val fixture = SutFixture(answers = emptyList())
        fixture.existing.writeText("the production vault")
        fixture.passwordOpensVaults(true)

        whenn()
        val result = runCatching { fixture.sut.create(fixture.existing) }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertFalse(fixture.existing.isSymbolicLink())
        assertEquals(emptyList<String>(), fixture.operatorFiles())
    }

    @Test
    fun `should refuse a file that doesn't exist`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = runCatching { fixture.sut.create(fixture.existing) }

        then()
        assertTrue("${fixture.existing}" in requireNotNull(result.exceptionOrNull()?.message))
        assertEquals(emptyList<String>(), fixture.operatorFiles())
    }

    @Test
    fun `should never replace the installed vault`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.saveVault()
        fixture.existing.writeText("another vault")

        whenn()
        val generated = runCatching { fixture.sut.create(existing = null) }
        val takenOver = runCatching { fixture.sut.create(fixture.existing) }

        then()
        assertTrue(generated.exceptionOrNull() is CommandRefused)
        assertTrue(takenOver.exceptionOrNull() is CommandRefused)
        assertEquals("the installed vault", fixture.operatorFolder.vault.readText())
        assertEquals("another vault", fixture.existing.readText())
    }

    @Test
    fun `should not create or edit a vault from a checkout`() = runUnitTest {
        given()
        val fixture = SutFixture(isRelease = false)

        whenn()
        val created = runCatching { fixture.sut.create(existing = null) }
        fixture.saveVault()
        val edited = runCatching { fixture.sut.edit(editor = null) }

        then()
        assertTrue(created.exceptionOrNull() is CommandRefused)
        assertTrue(edited.exceptionOrNull() is CommandRefused)
    }

    @Test
    fun `should edit the installed vault`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.saveVault()
        every { fixture.programs.run(any(), any()) } returns 0

        whenn()
        val exitCode = fixture.sut.edit(editor = null)

        then()
        assertEquals(0, exitCode)
        val command = listOf("ansible-vault", "edit", "${fixture.operatorFolder.vault}")
        verify(exactly = 1) { fixture.programs.run(command, match { it.environment["EDITOR"] == "vi" }) }
    }

    @Test
    fun `should edit the vault in the given editor`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.saveVault()
        every { fixture.programs.run(any(), any()) } returns 0

        whenn()
        fixture.sut.edit(editor = "code --wait")

        then()
        verify(exactly = 1) {
            fixture.programs.run(any(), match { it.environment["EDITOR"] == "code --wait" })
        }
    }

    @Test
    fun `should say how to create a vault when there is none to edit`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = runCatching { fixture.sut.edit(editor = null) }

        then()
        assertTrue("bookkme prod vault create" in requireNotNull(result.exceptionOrNull()?.message))
    }
}
