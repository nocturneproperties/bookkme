package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.access.FakeOperationsServer
import com.bookk.cli.event.EventOperations
import com.bookk.cli.event.ParkedEvents
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.FakeConsole
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class EventCommandsTest {

    private class SutFixture(vararg answers: String, allowsChanges: Boolean = true) {
        val console = FakeConsole(answers.toList())
        val prod = FakeOperationsServer(allowsChanges)
        val dev = FakeOperationsServer()
        private val sut = BookkmeCli(
            build = CliBuild(version = "1.2.3", isRelease = allowsChanges),
            console = console,
            operations = Operations(
                playbooks = mockk(),
                vault = mockVaultOperations(),
                backups = mockBackupOperations(),
                serverReleases = mockk(),
                checkAccess = mockk(),
                updateCli = mockk(),
                dev = mockDevOperations(),
                accounts = Environment.entries.associateWith { unusedAccountOperations() },
                legal = Environment.entries.associateWith { mockLegalOperations() },
                flags = Environment.entries.associateWith { mockFlagOperations() },
                traces = Environment.entries.associateWith { mockk() },
                events = mapOf(
                    Environment.PROD to EventOperations(Environment.PROD, ParkedEvents(prod), console),
                    Environment.DEV to EventOperations(Environment.DEV, ParkedEvents(dev), console),
                ),
            ),
        )

        init {
            listOf(prod, dev).forEach { server ->
                server.answers(
                    "events-list",
                    "events" to "authorization:auth.device_deleted:1:1:1797602700," +
                        "business:auth.user_deleted:1:0:1797602700," +
                        "notifications:auth.user_deleted:4:1:1797602700",
                )
                server.answers("events-replay", "requested" to "3")
            }
        }

        fun run(command: String): Int {
            return sut.run(command.split(" "))
        }
    }

    @Test
    fun `should show the parked events of each service by topic`() = runUnitTest {
        given()
        val fixture = SutFixture(allowsChanges = false)

        whenn()
        val exitCode = fixture.run("prod events list")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals(listOf("events-list" to emptyMap<String, String>()), fixture.prod.requests)
        val since = "since 18 Dec 2026, 14:05 UTC"
        assertEquals(
            listOf(
                "  authorization   auth.device_deleted   1 parked · $since · replay requested",
                "  business        auth.user_deleted     1 parked · $since",
                "  notifications   auth.user_deleted     4 parked · $since · replay requested for 1",
            ),
            fixture.console.output.lines().filter(String::isNotBlank),
        )
        assertTrue(fixture.console.questions.isEmpty())
    }

    @Test
    fun `should say when no event is parked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.prod.answers("events-list")

        whenn()
        val exitCode = fixture.run("prod events list")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertTrue("No event is parked." in fixture.console.output)
    }

    @Test
    fun `should request a replay after asking about production and record the request`() = runUnitTest {
        given()
        val fixture = SutFixture("142", "y")

        whenn()
        val exitCode = fixture.run("prod events replay notifications auth.user_deleted")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals(
            listOf(
                "events-list" to emptyMap(),
                "events-replay" to mapOf(
                    "request" to "142",
                    "service" to "notifications",
                    "topic" to "auth.user_deleted",
                    "expected" to "3",
                ),
            ),
            fixture.prod.requests,
        )
        assertTrue("notifications · auth.user_deleted · 4 parked" in fixture.console.output)
        assertTrue("Replay 3 events on PRODUCTION?" in fixture.console.questions.last())
        assertTrue("The replay of 3 events is requested · recorded under request 142" in fixture.console.output)
    }

    @Test
    fun `should request a replay on dev only`() = runUnitTest {
        given()
        val fixture = SutFixture("y")
        fixture.dev.answers("events-replay", "requested" to "1")

        whenn()
        val exitCode = fixture.run("dev events replay business auth.user_deleted --request 142")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals(listOf("events-list", "events-replay"), fixture.dev.requests.map { it.first })
        assertTrue("Replay 1 event on" in fixture.console.questions.single())
        assertTrue(fixture.prod.requests.isEmpty())
    }

    @Test
    fun `should refuse a topic that has no parked events in the service`() = runUnitTest {
        given()
        val commands = listOf(
            "prod events replay business auth.device_deleted --request 142",
            "prod events replay auth_group auth.user_deleted --request 142",
        )

        whenn()
        val fixtures = commands.map { command ->
            val fixture = SutFixture("y")
            fixture to fixture.run(command)
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue("is parked" in fixture.console.errors && "Nothing was changed." in fixture.console.errors)
            assertTrue("'events list'" in fixture.console.errors)
            assertEquals(listOf("events-list"), fixture.prod.requests.map { it.first })
            assertTrue(fixture.console.questions.isEmpty())
        }
    }

    @Test
    fun `should refuse a replay that is already requested for every event`() = runUnitTest {
        given()
        val fixture = SutFixture("y")

        whenn()
        val exitCode = fixture.run("prod events replay authorization auth.device_deleted --request 142")

        then()
        assertEquals(1, exitCode)
        assertTrue("already requested" in fixture.console.errors)
        assertEquals(listOf("events-list"), fixture.prod.requests.map { it.first })
        assertTrue(fixture.console.questions.isEmpty())
    }

    @Test
    fun `should change nothing unless the operator confirms`() = runUnitTest {
        given()
        val fixture = SutFixture("n")

        whenn()
        val exitCode = fixture.run("prod events replay business auth.user_deleted --request 142")

        then()
        assertEquals(1, exitCode)
        assertEquals("Nothing was changed.", fixture.console.errors)
        assertEquals(listOf("events-list"), fixture.prod.requests.map { it.first })
    }

    @Test
    fun `should only show what would be replayed with --check, also from a checkout`() = runUnitTest {
        given()
        val checked = SutFixture(allowsChanges = false)
        val changed = SutFixture("142", "y", allowsChanges = false)

        whenn()
        val exitCodes = listOf(
            checked.run("prod events replay notifications auth.user_deleted --check"),
            changed.run("prod events replay notifications auth.user_deleted"),
        )

        then()
        assertEquals(listOf(0, 1), exitCodes)
        assertTrue("Will do    replay 3 events on PRODUCTION" in checked.console.output)
        assertEquals(listOf("events-list"), checked.prod.requests.map { it.first })
        assertTrue(checked.console.questions.isEmpty() && changed.console.questions.isEmpty())
        assertTrue(changed.prod.requests.isEmpty())
    }

    @Test
    fun `should not claim success when the server requested something else`() = runUnitTest {
        given()
        val answers = listOf(arrayOf("requested" to "2"), emptyArray())

        whenn()
        val fixtures = answers.map { answer ->
            val fixture = SutFixture("y")
            fixture.prod.answers("events-replay", *answer)
            fixture to fixture.run("prod events replay notifications auth.user_deleted --request 142")
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue("'events list'" in fixture.console.errors)
            assertFalse("✓" in fixture.console.output)
        }
    }

    @Test
    fun `should refuse an answer it can't read`() = runUnitTest {
        given()
        val answers = listOf(
            "auth.user_deleted",
            "business:auth.user_deleted:1:0",
            "business:auth.user_deleted:one:0:1797602700",
            "business:auth.user_deleted:1:0:yesterday",
        )

        whenn()
        val fixtures = answers.map { answer ->
            val fixture = SutFixture()
            fixture.prod.answers("events-list", "events" to answer)
            fixture to fixture.run("prod events list")
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue("can't be read" in fixture.console.errors)
        }
    }

    @Test
    fun `should refuse a command that isn't complete`() = runUnitTest {
        given()
        val commands = listOf("prod events replay", "prod events replay notifications")

        whenn()
        val fixtures = commands.map { command ->
            val fixture = SutFixture("142", "y")
            fixture to fixture.run(command)
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertTrue(exitCode != 0)
            assertTrue(fixture.prod.requests.isEmpty() && fixture.console.questions.isEmpty())
        }
    }
}
