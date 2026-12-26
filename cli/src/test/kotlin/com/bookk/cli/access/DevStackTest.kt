package com.bookk.cli.access

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.system.FakeContainer
import com.bookk.cli.system.LocalDocker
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
import kotlin.io.path.readText

internal class DevStackTest {

    private class SutFixture {
        val home: Path = Files.createTempDirectory("home")
        val programs = mockk<Programs>()
        val localPlace = Place(home, mapOf("PATH" to "/bin"))
        val remoteDocker = mapOf("DOCKER_HOST" to "ssh://root@203.0.113.10", "DOCKER_CONTEXT" to "swarm-manager")
        val sut = DevStack(
            EmbeddedDeployment(),
            LocalDocker(programs, operatorPlace = Place(home, localPlace.environment + remoteDocker)),
            programs,
        )

        fun runs(vararg containers: FakeContainer) {
            every { programs.read(match { "ps" in it }, localPlace) } answers {
                FakeContainer.list(containers.toList(), firstArg())
            }
            every { programs.read(match { "inspect" in it }, localPlace) } returns
                "PATH=/bin\nAPPLICATION_BLIND_INDEX_KEY=a2V5==\n"
        }
    }

    @Test
    fun `should install the embedded procedures into the local database only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val procedures = Path.of("../deployment/ansible/roles/ssh_access/files/operations.sql").readText()
        fixture.runs(APP, DATABASE)
        every { fixture.programs.send(any(), any(), any()) } returns ""

        whenn()
        fixture.sut.requireReady()

        then()
        verify(exactly = 1) {
            fixture.programs.send(
                match { it.take(6) == listOf("docker", "--context", "default", "exec", "--interactive", "db") },
                procedures,
                fixture.localPlace,
            )
        }
    }

    @Test
    fun `should run the server's own program with the index key of the running app`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val commands = mutableListOf<List<String>>()
        val places = mutableListOf<Place>()
        val keys = mutableListOf<String>()
        fixture.runs(APP, DATABASE, OTHER_DATABASE)
        every { fixture.programs.send(capture(commands), "email=a@b.c\n", capture(places)) } answers {
            val (program, keyFile) = commands.last().last().split(" ", limit = 2)
            assertEquals("cat", program)
            keys += Path.of(keyFile.removeSurrounding("'")).readText()
            "state=active\n"
        }

        whenn()
        val answer = fixture.sut.send("account-find", mapOf("email" to "a@b.c"))

        then()
        assertEquals(mapOf("state" to "active"), answer)
        assertEquals("account-find", places.single().environment["SSH_ORIGINAL_COMMAND"])
        assertEquals(listOf("a2V5=="), keys)
        assertTrue(commands.single()[2].endsWith("bookkme-operations.py"))
        assertTrue("docker --context default exec --interactive --user mysql db mariadb" in commands.single()[8])
        verify(exactly = 1) {
            fixture.programs.read(match { "inspect" in it && it.takeLast(2) == listOf("app", "db") }, any())
        }
    }

    @Test
    fun `should never touch the database of another project's dev stack`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.runs(OTHER_DATABASE)

        whenn()
        val refused = runCatching { fixture.sut.requireReady() }.exceptionOrNull()

        then()
        assertTrue(refused is CommandRefused) { "$refused" }
        assertTrue("isn't running" in refused?.message.orEmpty())
        verify(exactly = 0) { fixture.programs.send(any(), any(), any()) }
    }

    @Test
    fun `should say when the dev stack isn't running or its database isn't ready`() = runUnitTest {
        given()
        val stopped = SutFixture().apply { runs() }
        val empty = SutFixture().apply { runs(DATABASE) }
        every { empty.programs.send(any(), any(), any()) } returns null

        whenn()
        val refused = listOf(stopped, empty).map { runCatching { it.sut.requireReady() }.exceptionOrNull() }

        then()
        assertTrue(refused.all { it is CommandRefused })
        assertTrue("isn't running" in refused.first()?.message.orEmpty())
    }

    private companion object {
        const val FOLDER = "/work/bookkme/deployment/dev"
        val DEV_LABEL = mapOf("com.bookkme.dev" to "true")
        val APP = FakeContainer.ofStack("app", "monolith", "Up 3 minutes", FOLDER, DEV_LABEL)
        val DATABASE = FakeContainer.ofStack("db", "database", "Up 3 minutes", FOLDER, DEV_LABEL)
        val OTHER_DATABASE = FakeContainer.ofStack("x1", "database", "Up 2 days", "/work/shop/deployment/dev")
    }
}
