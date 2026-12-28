package com.bookk.cli.access

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.system.OperatorFolder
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

internal class OperationsLoginTest {

    private class SutFixture(isRelease: Boolean = true) {
        private val build = CliBuild(version = "1.2.3", isRelease = isRelease)
        val operatorFolder = OperatorFolder(Files.createTempDirectory("home"))
        val programs = mockk<Programs>()
        val server = FakeServerSetup(programs)
        private val program = OperationsProgram(build, EmbeddedDeployment())
        private val ansible = Ansible(EmbeddedDeployment(), operatorFolder, programs, environment = emptyMap())
        private val databaseServer = DatabaseServer(operatorFolder, ansible, programs)
        val sut = OperationsLogin(build, program, databaseServer, programs, server.place)
    }

    @Test
    fun `should only be ready on the remembered server with the same program and procedures`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val unknownServer = runCatching { fixture.sut.requireReady() }.exceptionOrNull()
        fixture.operatorFolder.saveServer("203.0.113.11")

        whenn()
        val results = listOf(fixture.server.embeddedProcedures, "another", "none").map { procedures ->
            fixture.server.runs(release = "1.2.3", digest = fixture.server.embeddedProgram, procedures = procedures)
            runCatching { fixture.sut.requireReady() }.exceptionOrNull()
        }

        then()
        assertTrue("--server" in unknownServer?.message.orEmpty())
        assertNull(results[0])
        assertTrue("infra apply --tags ssh" in results[1]?.message.orEmpty())
        assertTrue("doesn't have the database" in results[2]?.message.orEmpty())
    }

    @Test
    fun `should read the server from the vault once for a whole command`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val command = slot<List<String>>()
        fixture.operatorFolder.saveServer("203.0.113.99")
        fixture.server.runs(release = "1.2.3", digest = fixture.server.embeddedProgram)
        fixture.server.isInVault(fixture.operatorFolder, "203.0.113.11\n")
        every { fixture.programs.send(capture(command), any(), any()) } returns "state=active\n"

        whenn()
        fixture.sut.requireReady()
        fixture.sut.send("account-find", mapOf("email" to "a@b.c"))
        fixture.sut.send("account-hold", mapOf("email" to "a@b.c"))

        then()
        assertEquals(listOf("203.0.113.11", "access"), fixture.server.commands.single().takeLast(2))
        assertEquals(listOf("203.0.113.11", "account-hold"), command.captured.takeLast(2))
        assertEquals(1, fixture.server.vaultReads)
    }

    @Test
    fun `should read the vault again for the next command`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.runs(release = "1.2.3", digest = fixture.server.embeddedProgram)
        fixture.server.isInVault(fixture.operatorFolder, "203.0.113.11\n")
        fixture.sut.requireReady()
        fixture.server.isInVault(fixture.operatorFolder, "203.0.113.12\n")

        whenn()
        fixture.sut.requireReady()

        then()
        assertEquals(listOf("203.0.113.12", "access"), fixture.server.commands.last().takeLast(2))
    }

    @Test
    fun `should not fall back to the remembered server when the vault can't be read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.operatorFolder.saveServer("203.0.113.99")
        fixture.server.isInVault(fixture.operatorFolder, null)

        whenn()
        val refused = runCatching { fixture.sut.requireReady() }.exceptionOrNull()

        then()
        assertTrue(refused is CommandRefused)
        assertTrue("from the vault" in refused?.message.orEmpty())
        assertTrue(fixture.server.commands.isEmpty())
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
