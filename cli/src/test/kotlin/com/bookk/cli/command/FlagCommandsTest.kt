package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.access.FakeOperationsServer
import com.bookk.cli.flag.FeatureFlags
import com.bookk.cli.flag.FlagOperations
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

internal class FlagCommandsTest {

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
                traces = Environment.entries.associateWith { mockk() },
                events = Environment.entries.associateWith { mockEventOperations() },
                flags = mapOf(
                    Environment.PROD to FlagOperations(Environment.PROD, FeatureFlags(prod), console),
                    Environment.DEV to FlagOperations(Environment.DEV, FeatureFlags(dev), console),
                ),
            ),
        )

        init {
            listOf(prod, dev).forEach { server ->
                server.answers(
                    "flag-list",
                    "flags" to "night_mode:on:server:business,booking_subscription:off:apps:appointments",
                )
                server.answers(
                    "flag-set",
                    "flags" to "night_mode:on:server:business,booking_subscription:on:apps:appointments",
                )
            }
        }

        fun run(command: String): Int {
            return sut.run(command.split(" "))
        }
    }

    @Test
    fun `should show every flag, whether it is on, who can see it and which service owns it`() = runUnitTest {
        given()
        val fixture = SutFixture(allowsChanges = false)

        whenn()
        val exitCode = fixture.run("prod flag list")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals(listOf("flag-list" to emptyMap<String, String>()), fixture.prod.requests)
        val lines = fixture.console.output.lines().filter(String::isNotBlank)
        assertEquals(
            listOf(
                "  night_mode             on · server only · business",
                "  booking_subscription   off · visible to the apps · appointments",
            ),
            lines,
        )
        assertTrue(fixture.console.questions.isEmpty())
    }

    @Test
    fun `should say when the server has no flags`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.prod.answers("flag-list")

        whenn()
        val exitCode = fixture.run("prod flag list")

        then()
        assertEquals(0, exitCode)
        assertTrue("no feature flags" in fixture.console.output)
    }

    @Test
    fun `should turn a flag on after asking about production and record the request`() = runUnitTest {
        given()
        val fixture = SutFixture("142", "y")

        whenn()
        val exitCode = fixture.run("prod flag set booking_subscription on")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals(
            listOf(
                "flag-list" to emptyMap(),
                "flag-set" to mapOf("request" to "142", "flag" to "booking_subscription", "enabled" to "1"),
            ),
            fixture.prod.requests,
        )
        assertTrue("booking_subscription · off · visible to the apps" in fixture.console.output)
        assertTrue("Turn on booking_subscription on PRODUCTION?" in fixture.console.questions.last())
        assertTrue("booking_subscription is on · recorded under request 142" in fixture.console.output)
    }

    @Test
    fun `should turn a flag off and tell when only the server uses it`() = runUnitTest {
        given()
        val fixture = SutFixture("y")
        fixture.prod.answers(
            "flag-set",
            "flags" to "night_mode:off:server:business,booking_subscription:off:apps:appointments",
        )

        whenn()
        val exitCode = fixture.run("prod flag set night_mode off --request 142")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals("0", fixture.prod.requests.last().second["enabled"])
        assertTrue("Turn off night_mode on PRODUCTION?" in fixture.console.questions.single())
        assertFalse("next start" in fixture.console.output)
    }

    @Test
    fun `should change a flag on dev only`() = runUnitTest {
        given()
        val fixture = SutFixture("y")

        whenn()
        val exitCode = fixture.run("dev flag set booking_subscription on --request 142")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals(listOf("flag-list", "flag-set"), fixture.dev.requests.map { it.first })
        assertTrue(fixture.prod.requests.isEmpty())
    }

    @Test
    fun `should refuse a flag the server doesn't know and name those it knows`() = runUnitTest {
        given()
        val fixture = SutFixture("y")

        whenn()
        val exitCode = fixture.run("prod flag set subscription on --request 142")

        then()
        assertEquals(1, exitCode)
        assertTrue("doesn't know the flag 'subscription'" in fixture.console.errors)
        assertTrue("night_mode, booking_subscription" in fixture.console.errors)
        assertTrue("Nothing was changed." in fixture.console.errors)
        assertEquals(listOf("flag-list"), fixture.prod.requests.map { it.first })
        assertTrue(fixture.console.questions.isEmpty())
    }

    @Test
    fun `should refuse a flag that is already in the requested state`() = runUnitTest {
        given()
        val fixture = SutFixture("y")

        whenn()
        val exitCode = fixture.run("prod flag set booking_subscription off --request 142")

        then()
        assertEquals(1, exitCode)
        assertEquals("booking_subscription is already off. Nothing was changed.", fixture.console.errors)
        assertEquals(listOf("flag-list"), fixture.prod.requests.map { it.first })
    }

    @Test
    fun `should change nothing unless the operator confirms`() = runUnitTest {
        given()
        val fixture = SutFixture("n")

        whenn()
        val exitCode = fixture.run("prod flag set booking_subscription on --request 142")

        then()
        assertEquals(1, exitCode)
        assertEquals("Nothing was changed.", fixture.console.errors)
        assertEquals(listOf("flag-list"), fixture.prod.requests.map { it.first })
    }

    @Test
    fun `should only show what would change with --check, also from a checkout`() = runUnitTest {
        given()
        val checked = SutFixture(allowsChanges = false)
        val changed = SutFixture("142", "y", allowsChanges = false)

        whenn()
        val exitCodes = listOf(
            checked.run("prod flag set booking_subscription on --check"),
            changed.run("prod flag set booking_subscription on"),
        )

        then()
        assertEquals(listOf(0, 1), exitCodes)
        assertTrue("Will do    turn it on for everyone on PRODUCTION" in checked.console.output)
        assertEquals(listOf("flag-list"), checked.prod.requests.map { it.first })
        assertTrue(checked.console.questions.isEmpty() && changed.console.questions.isEmpty())
        assertTrue(changed.prod.requests.isEmpty())
    }

    @Test
    fun `should not claim success when the server reads back something else`() = runUnitTest {
        given()
        val fixture = SutFixture("y")
        fixture.prod.answers("flag-set", "flags" to "booking_subscription:off:apps:appointments")

        whenn()
        val exitCode = fixture.run("prod flag set booking_subscription on --request 142")

        then()
        assertEquals(1, exitCode)
        assertTrue("still off" in fixture.console.errors)
        assertFalse("✓" in fixture.console.output)
    }

    @Test
    fun `should refuse an answer it can't read`() = runUnitTest {
        given()
        val answers =
            listOf(
                "booking_subscription",
                "booking_subscription:on:apps",
                "booking_subscription:maybe:apps:appointments",
                "booking_subscription:on:everyone:appointments",
            )

        whenn()
        val fixtures = answers.map { answer ->
            val fixture = SutFixture()
            fixture.prod.answers("flag-list", "flags" to answer)
            fixture to fixture.run("prod flag list")
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue("can't be read" in fixture.console.errors)
        }
    }

    @Test
    fun `should refuse a command that isn't complete or valid`() = runUnitTest {
        given()
        val commands =
            listOf("prod flag set", "prod flag set booking_subscription", "prod flag set booking_subscription true")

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
