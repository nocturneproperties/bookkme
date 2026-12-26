package com.bookk.cli.access

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.system.FakeConsole
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.readBytes

internal class OperationsLoginTest {

    private class SutFixture(isRelease: Boolean = true) {
        val home: Path = Files.createTempDirectory("home")
        val operatorFolder = OperatorFolder(home)
        val console = FakeConsole()
        val programs = mockk<Programs>()
        val environment = mapOf("SSH_AUTH_SOCK" to "/agent")
        val commands = mutableListOf<List<String>>()
        val embeddedDigest = digestOf("bookkme-operations.py")
        val embeddedProcedures = digestOf("operations.sql")
        val sut = OperationsLogin(
            build = CliBuild(version = "1.2.3", isRelease = isRelease),
            deployment = EmbeddedDeployment(),
            operatorFolder = operatorFolder,
            programs = programs,
            place = Place(home, environment),
            console = console,
        )

        fun serverAnswers(answer: String?) {
            every { programs.read(capture(commands), Place(home, environment)) } returns answer
        }

        fun serverRuns(release: String, digest: String, procedures: String = embeddedProcedures) {
            serverAnswers(
                "operator=anna\nlevel=operations\nrelease=$release\ndigest=$digest\nprocedures=$procedures\n",
            )
        }

        private fun digestOf(file: String): String {
            val content = Path.of("../deployment/ansible/roles/ssh_access/files/$file").readBytes()
            return MessageDigest.getInstance("SHA-256").digest(content).toHexString()
        }
    }

    @Test
    fun `should show the name and level the server read from the key`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.serverRuns(release = "1.2.3", digest = fixture.embeddedDigest)

        whenn()
        fixture.sut.check(server = "203.0.113.11")

        then()
        val options = listOf("-T", "-o", "ClearAllForwardings=yes", "-o", "ConnectTimeout=15", "-l", "operations")
        assertEquals("The server knows you as anna, with the operations level.", fixture.console.output)
        assertEquals(listOf(listOf("ssh") + options + listOf("203.0.113.11", "access")), fixture.commands)
    }

    @Test
    fun `should accept a server set up by another release with the same program`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.serverRuns(release = "1.0.0", digest = fixture.embeddedDigest)

        whenn()
        fixture.sut.check(server = "203.0.113.11")

        then()
        assertTrue("anna" in fixture.console.output)
    }

    @Test
    fun `should remember the server that answered`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.serverRuns(release = "1.2.3", digest = fixture.embeddedDigest)
        fixture.sut.check(server = "203.0.113.11")

        whenn()
        fixture.sut.check(server = null)

        then()
        assertEquals("203.0.113.11", fixture.operatorFolder.readServer())
        assertEquals(2, fixture.commands.size)
        assertEquals(fixture.commands.first(), fixture.commands.last())
    }

    @Test
    fun `should ask for the server when none is known`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = runCatching { fixture.sut.check(server = null) }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertTrue("--server" in result.exceptionOrNull()?.message.orEmpty())
        verify(exactly = 0) { fixture.programs.read(any(), any()) }
    }

    @Test
    fun `should never pass something that isn't an address to ssh`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val addresses = listOf("-oProxyCommand=sh", "", "root@203.0.113.11", "203.0.113.11 sh")

        whenn()
        val results = addresses.map { runCatching { fixture.sut.check(server = it) } }

        then()
        assertTrue(results.all { it.exceptionOrNull() is CommandRefused })
        verify(exactly = 0) { fixture.programs.read(any(), any()) }
    }

    @Test
    fun `should refuse and remember nothing when the server doesn't let the operator in`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.serverAnswers(null)

        whenn()
        val result = runCatching { fixture.sut.check(server = "203.0.113.11") }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertNull(fixture.operatorFolder.readServer())
    }

    @Test
    fun `should refuse an answer that isn't from the operations login`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.serverAnswers("Welcome to Ubuntu\n")

        whenn()
        val result = runCatching { fixture.sut.check(server = "203.0.113.11") }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertNull(fixture.operatorFolder.readServer())
    }

    @Test
    fun `should say to update the server when its program is older`() = runUnitTest {
        given()
        val releases = listOf("1.1.0", "1.2.3")
        val fixture = SutFixture()

        whenn()
        val messages = releases.map { release ->
            fixture.serverRuns(release, digest = "another")
            runCatching { fixture.sut.check(server = "203.0.113.11") }.exceptionOrNull()
        }

        then()
        messages.forEach { refused ->
            assertTrue(refused is CommandRefused)
            assertTrue("bookkme prod infra apply --tags ssh" in refused?.message.orEmpty())
            assertFalse("install.sh" in refused?.message.orEmpty())
        }
    }

    @Test
    fun `should say to update bookkme first when no release set up the server`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.serverRuns(release = "0.0.0", digest = "another")

        whenn()
        val refused = runCatching { fixture.sut.check(server = "203.0.113.11") }.exceptionOrNull()

        then()
        val message = refused?.message.orEmpty()
        assertTrue(refused is CommandRefused)
        assertTrue("install.sh | bash\n" in message)
        assertTrue(message.indexOf("install.sh") < message.indexOf("bookkme prod infra apply --tags ssh"))
        assertFalse("0.0.0" in message)
    }

    @Test
    fun `should say to update bookkme when the server's program is newer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.serverRuns(release = "1.3.0", digest = "another")

        whenn()
        val refused = runCatching { fixture.sut.check(server = "203.0.113.11") }.exceptionOrNull()

        then()
        assertTrue(refused is CommandRefused)
        assertTrue("install.sh | bash -s -- 1.3.0" in refused?.message.orEmpty())
        assertFalse("infra apply" in refused?.message.orEmpty())
    }

    @Test
    fun `should show the level but not remember a server without the database`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.serverRuns(release = "1.2.3", digest = fixture.embeddedDigest, procedures = "none")

        whenn()
        fixture.sut.check(server = "203.0.113.10")

        then()
        assertTrue("anna, with the operations level" in fixture.console.output)
        assertTrue("doesn't have the database" in fixture.console.output)
        assertNull(fixture.operatorFolder.readServer())
    }

    @Test
    fun `should only be ready on the remembered server with the same program and procedures`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val unknownServer = runCatching { fixture.sut.requireReady() }.exceptionOrNull()
        fixture.operatorFolder.saveServer("203.0.113.11")

        whenn()
        val results = listOf(fixture.embeddedProcedures, "another", "none").map { procedures ->
            fixture.serverRuns(release = "1.2.3", digest = fixture.embeddedDigest, procedures = procedures)
            runCatching { fixture.sut.requireReady() }.exceptionOrNull()
        }

        then()
        assertTrue("--server" in unknownServer?.message.orEmpty())
        assertNull(results[0])
        assertTrue("infra apply --tags ssh" in results[1]?.message.orEmpty())
        assertTrue("doesn't have the database" in results[2]?.message.orEmpty())
    }

    @Test
    fun `should send the fields as input and never in the command`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val command = slot<List<String>>()
        fixture.operatorFolder.saveServer("203.0.113.11")
        every { fixture.programs.send(capture(command), "email=a@b.c\n", any()) } returns "state=active\n"

        whenn()
        val answer = fixture.sut.send("account-find", mapOf("email" to "a@b.c"))

        then()
        assertEquals(mapOf("state" to "active"), answer)
        assertEquals(listOf("203.0.113.11", "account-find"), command.captured.takeLast(2))
        assertFalse(command.captured.any { "a@b.c" in it })
    }

    @Test
    fun `should pass on a refusal and not claim that nothing changed when no answer came`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.operatorFolder.saveServer("203.0.113.11")

        whenn()
        val messages = listOf("refused=No account has this email address.\n", null).map { answer ->
            every { fixture.programs.send(any(), any(), any()) } returns answer
            runCatching { fixture.sut.send("recovery-count", emptyMap()) }.exceptionOrNull()
        }

        then()
        assertTrue(messages.all { it is CommandRefused })
        assertEquals("No account has this email address.", messages.first()?.message)
        assertTrue("Check what changed" in messages.last()?.message.orEmpty())
    }

    @Test
    fun `should not send a value that would add another field`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.operatorFolder.saveServer("203.0.113.11")

        whenn()
        val result = runCatching { fixture.sut.send("account-find", mapOf("email" to "a@b.c\nhours=1")) }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        verify(exactly = 0) { fixture.programs.send(any(), any(), any()) }
    }

    @Test
    fun `should allow changes only from a release`() = runUnitTest {
        given()
        val fixtures = listOf(SutFixture(isRelease = true), SutFixture(isRelease = false))

        whenn()
        val refused = fixtures.map { runCatching { it.sut.requireChangesAllowed() }.exceptionOrNull() }

        then()
        assertNull(refused.first())
        assertTrue(refused.last() is CommandRefused)
    }
}
