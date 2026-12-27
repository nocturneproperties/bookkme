package com.bookk.cli.access

import com.bookk.cli.CommandRefused
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.system.FakeConsole
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Programs
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

internal class CheckAccessTest {

    private class SutFixture {
        private val build = CliBuild(version = "1.2.3", isRelease = true)
        val operatorFolder = OperatorFolder(Files.createTempDirectory("home"))
        val programs = mockk<Programs>()
        val server = FakeServerSetup(programs)
        private val program = OperationsProgram(build, EmbeddedDeployment())
        private val ansible = Ansible(EmbeddedDeployment(), operatorFolder, programs, environment = emptyMap())
        private val databaseServer = DatabaseServer(operatorFolder, ansible, programs)
        private val login = OperationsLogin(build, program, databaseServer, programs, server.place)
        val console = FakeConsole()
        val sut = CheckAccess(login, program, databaseServer, console)
    }

    @Test
    fun `should show the name and level the server read from the key`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.runs(release = "1.2.3", digest = fixture.server.embeddedProgram)

        whenn()
        fixture.sut.invoke(server = "203.0.113.11")

        then()
        val options = listOf("-T", "-o", "ClearAllForwardings=yes", "-o", "ConnectTimeout=15", "-l", "operations")
        assertEquals("The server knows you as anna, with the operations level.", fixture.console.output)
        assertEquals(listOf(listOf("ssh") + options + listOf("203.0.113.11", "access")), fixture.server.commands)
    }

    @Test
    fun `should accept a server set up by another release with the same program`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.runs(release = "1.0.0", digest = fixture.server.embeddedProgram)

        whenn()
        fixture.sut.invoke(server = "203.0.113.11")

        then()
        assertTrue("anna" in fixture.console.output)
    }

    @Test
    fun `should remember the server that answered`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.runs(release = "1.2.3", digest = fixture.server.embeddedProgram)
        fixture.sut.invoke(server = "203.0.113.11")

        whenn()
        fixture.sut.invoke(server = null)

        then()
        assertEquals("203.0.113.11", fixture.operatorFolder.readServer())
        assertEquals(2, fixture.server.commands.size)
        assertEquals(fixture.server.commands.first(), fixture.server.commands.last())
    }

    @Test
    fun `should check the server in the vault without being told its address`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.runs(release = "1.2.3", digest = fixture.server.embeddedProgram)
        fixture.server.isInVault(fixture.operatorFolder, "203.0.113.11\n")

        whenn()
        fixture.sut.invoke(server = null)

        then()
        assertEquals(listOf("203.0.113.11", "access"), fixture.server.commands.single().takeLast(2))
        assertNull(fixture.operatorFolder.readServer())
    }

    @Test
    fun `should check a named server without opening or overruling the vault`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.runs(release = "1.2.3", digest = fixture.server.embeddedProgram)
        fixture.server.isInVault(fixture.operatorFolder, "203.0.113.11\n")

        whenn()
        fixture.sut.invoke(server = "203.0.113.12")

        then()
        assertEquals(listOf("203.0.113.12", "access"), fixture.server.commands.single().takeLast(2))
        assertEquals(0, fixture.server.vaultReads)
        assertNull(fixture.operatorFolder.readServer())
    }

    @Test
    fun `should ask for the server when none is known`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = runCatching { fixture.sut.invoke(server = null) }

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
        val results = addresses.map { runCatching { fixture.sut.invoke(server = it) } }

        then()
        assertTrue(results.all { it.exceptionOrNull() is CommandRefused })
        verify(exactly = 0) { fixture.programs.read(any(), any()) }
    }

    @Test
    fun `should refuse and remember nothing when the server doesn't let the operator in`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.answers(null)

        whenn()
        val result = runCatching { fixture.sut.invoke(server = "203.0.113.11") }

        then()
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertNull(fixture.operatorFolder.readServer())
    }

    @Test
    fun `should refuse an answer that isn't from the operations login`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.answers("Welcome to Ubuntu\n")

        whenn()
        val result = runCatching { fixture.sut.invoke(server = "203.0.113.11") }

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
            fixture.server.runs(release, digest = "another")
            runCatching { fixture.sut.invoke(server = "203.0.113.11") }.exceptionOrNull()
        }

        then()
        messages.forEach { refused ->
            assertTrue(refused is CommandRefused)
            assertTrue("bookkme prod infra apply --tags ssh" in refused?.message.orEmpty())
            assertFalse("bookkme update" in refused?.message.orEmpty())
        }
    }

    @Test
    fun `should say to update bookkme first when no release set up the server`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.runs(release = "0.0.0", digest = "another")

        whenn()
        val refused = runCatching { fixture.sut.invoke(server = "203.0.113.11") }.exceptionOrNull()

        then()
        val message = refused?.message.orEmpty()
        assertTrue(refused is CommandRefused)
        assertTrue("\n  bookkme update\n" in message)
        assertTrue(message.indexOf("bookkme update") < message.indexOf("bookkme prod infra apply --tags ssh"))
        assertFalse("0.0.0" in message)
    }

    @Test
    fun `should say to update bookkme when the server's program is newer`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.runs(release = "1.3.0", digest = "another")

        whenn()
        val refused = runCatching { fixture.sut.invoke(server = "203.0.113.11") }.exceptionOrNull()

        then()
        assertTrue(refused is CommandRefused)
        assertTrue("bookkme update 1.3.0" in refused?.message.orEmpty())
        assertFalse("infra apply" in refused?.message.orEmpty())
    }

    @Test
    fun `should show the level but not remember a server without the database`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.server.runs(release = "1.2.3", digest = fixture.server.embeddedProgram, procedures = "none")

        whenn()
        fixture.sut.invoke(server = "203.0.113.10")

        then()
        assertTrue("anna, with the operations level" in fixture.console.output)
        assertTrue("doesn't have the database" in fixture.console.output)
        assertNull(fixture.operatorFolder.readServer())
    }
}
