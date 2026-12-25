package com.bookk.cli.backup

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.ansible.installAnsible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.server.ServerReleases
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class OperatorBackupsTest {

    private class SutFixture(isRelease: Boolean = true) {
        val home: Path = Files.createTempDirectory("home")
        val operatorFolder = OperatorFolder(home)
        val programs = mockk<Programs>()
        val serverReleases = mockk<ServerReleases>()
        val commands = mutableListOf<List<String>>()
        val sut = OperatorBackups(
            build = CliBuild(version = "1.2.3", isRelease = isRelease),
            operatorFolder = operatorFolder,
            ansible = Ansible(EmbeddedDeployment(), programs, environment = emptyMap()),
            serverReleases = serverReleases,
            programs = programs,
        )

        init {
            programs.installAnsible()
            operatorFolder.vault.parent.createDirectories()
            operatorFolder.vault.writeText("the vault")
            home.resolve(".bookkme/backups").createDirectories().resolve("dump").writeText("a dump")
        }

        fun keysAreAt(source: String?) {
            every { programs.read(match { it.last() == "scripts/backup-keys-source.sh" }, any()) } answers {
                val folder = secondArg<Place>().folder
                assertEquals("the vault", folder.resolve("inventory/group_vars/all/vault.yml").readText())
                source
            }
        }

        fun scriptAnswers(exitCode: Int) {
            every { programs.run(any(), any()) } answers {
                val folder = secondArg<Place>().folder
                assertTrue(folder.resolve("scripts/backup-restore.sh").exists())
                assertEquals("a dump", folder.resolve("backups/dump").readText())
                commands += firstArg<List<String>>()
                exitCode
            }
        }
    }

    @Test
    fun `should restore the fetched backups with the keys of the backup node`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.keysAreAt("root@manager:/srv/keys\n")
        fixture.scriptAnswers(3)

        whenn()
        val exitCode = fixture.sut.drill(until = null)
        fixture.sut.drill(until = "2026-11-02 14:30:00")

        then()
        val drill = SCRIPT + listOf("drill", "backups", "--keys-from", "root@manager:/srv/keys")
        assertEquals(3, exitCode)
        assertEquals(listOf(drill, drill + listOf("--until", "2026-11-02 14:30:00")), fixture.commands)
    }

    @Test
    fun `should not start a drill when the keys can't be found`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.keysAreAt(null)

        whenn()
        val result = runCatching { fixture.sut.drill(until = null) }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        verify(exactly = 0) { fixture.programs.run(any(), any()) }
    }

    @Test
    fun `should rehearse the migrations of a released server version`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.serverReleases.requireSupported("0.25.0") } returns Unit
        every { fixture.serverReleases.unpack("0.25.0", any()) } returns Path("/unpacked/server")
        fixture.scriptAnswers(1)

        whenn()
        val exitCode = fixture.sut.rehearseVersion("0.25.0", until = "2026-11-02 14:30:00")

        then()
        val rehearse = SCRIPT + listOf("rehearse", "backups", "--migrations-from", "/unpacked/server")
        assertEquals(1, exitCode)
        assertEquals(listOf(rehearse + listOf("--until", "2026-11-02 14:30:00")), fixture.commands)
    }

    @Test
    fun `should not rehearse a server version that needs a newer bookkme`() = runUnitTest {
        given()
        val fixture = SutFixture()
        every { fixture.serverReleases.requireSupported("0.30.0") } throws CommandRefused("needs bookkme 1.3.0")

        whenn()
        val result = runCatching { fixture.sut.rehearseVersion("0.30.0", until = null) }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        verify(exactly = 0) { fixture.serverReleases.unpack(any(), any()) }
        verify(exactly = 0) { fixture.programs.run(any(), any()) }
    }

    @Test
    fun `should rehearse the migrations of a checkout without downloading anything`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.scriptAnswers(0)

        whenn()
        fixture.sut.rehearseCheckout(Path("checkout"), until = null)

        then()
        val checkout = "${Path("checkout").toAbsolutePath()}"
        assertEquals(listOf(SCRIPT + listOf("rehearse", "backups", "--migrations-from", checkout)), fixture.commands)
        verify(exactly = 0) { fixture.serverReleases.unpack(any(), any()) }
    }

    @Test
    fun `should not touch backups when built from a checkout`() = runUnitTest {
        given()
        val fixture = SutFixture(isRelease = false)

        whenn()
        val results = listOf(
            runCatching { fixture.sut.drill(until = null) },
            runCatching { fixture.sut.rehearseVersion("0.25.0", until = null) },
            runCatching { fixture.sut.rehearseCheckout(Path("checkout"), until = null) },
        )

        then()
        assertTrue(results.all { it.exceptionOrNull() is CommandRefused })
        verify(exactly = 0) { fixture.programs.run(any(), any()) }
    }

    private companion object {
        val SCRIPT = listOf("bash", "scripts/backup-restore.sh")
    }
}
