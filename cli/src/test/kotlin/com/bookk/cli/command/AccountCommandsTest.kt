package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.access.FakeOperationsServer
import com.bookk.cli.account.AccountOperations
import com.bookk.cli.account.Accounts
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

internal class AccountCommandsTest {

    private class SutFixture(vararg answers: String, allowsChanges: Boolean = true) {
        val console = FakeConsole(answers.toList())
        val prod = FakeOperationsServer(allowsChanges)
        val dev = FakeOperationsServer()
        val sut = BookkmeCli(
            build = CliBuild(version = "1.2.3", isRelease = allowsChanges),
            console = console,
            operations = Operations(
                playbooks = mockk(),
                vault = mockVaultOperations(),
                backups = mockBackupOperations(),
                serverReleases = mockk(),
                checkAccess = mockk(),
                accounts = mapOf(
                    Environment.PROD to AccountOperations(Environment.PROD, Accounts(prod), console),
                    Environment.DEV to AccountOperations(Environment.DEV, Accounts(dev), console),
                ),
            ),
        )

        fun run(command: String): Int {
            return sut.run(command.split(" "))
        }

        fun sentToProd(): List<String> {
            return prod.requests.map { it.first }
        }
    }

    private companion object {
        const val EMAIL = "someone@example.com"
        const val ACCOUNT = "0f8fad5bd9cb469fa16570867728950e"
        const val OPEN_UNTIL = "1798380300"
        val FOUND = arrayOf("account" to ACCOUNT, "state" to "active", "hold" to "0")
        val FOUND_OPEN = FOUND + ("recovery_until" to OPEN_UNTIL)
        val CHANGE = mapOf("email" to EMAIL, "account" to ACCOUNT, "request" to "142")
    }

    @Test
    fun `should show an account without showing its email address`() = runUnitTest {
        given()
        val fixture = SutFixture(EMAIL)
        fixture.prod.answers(
            "account-find",
            "account" to ACCOUNT,
            "state" to "deletion scheduled",
            "deletes_at" to OPEN_UNTIL,
            "hold" to "1",
        )

        whenn()
        val exitCode = fixture.run("prod account find")

        then()
        assertEquals(0, exitCode)
        assertTrue(
            "deletion scheduled for 27 Dec 2026, 14:05 UTC · on hold · recovery closed" in fixture.console.output,
        )
        assertTrue("0f8fad5b-d9cb-469f-a165-70867728950e" in fixture.console.output)
        assertFalse(EMAIL in fixture.console.output)
        assertEquals(1, fixture.console.hiddenQuestions.size)
        assertEquals(listOf("account-find" to mapOf("email" to EMAIL)), fixture.prod.requests)
    }

    @Test
    fun `should open recovery for the account that was shown, after asking about production`() = runUnitTest {
        given()
        val fixture = SutFixture("142", EMAIL, "y")
        fixture.prod.answers("account-find", *FOUND)
        fixture.prod.answers("recovery-open", *FOUND_OPEN)

        whenn()
        val exitCode = fixture.run("prod recovery open")

        then()
        assertEquals(0, exitCode)
        assertEquals("Open recovery on PRODUCTION for 48 hours? [y/N] ", fixture.console.questions.last())
        assertEquals("recovery-open" to CHANGE + ("hours" to "48"), fixture.prod.requests.last())
        assertTrue("open until 27 Dec 2026, 14:05 UTC · recorded under request 142" in fixture.console.output)
        assertFalse(EMAIL in fixture.console.output)
    }

    @Test
    fun `should run the same command on dev only`() = runUnitTest {
        given()
        val fixture = SutFixture(EMAIL, "yes")
        fixture.dev.answers("account-find", *FOUND)
        fixture.dev.answers("recovery-open", *FOUND_OPEN)

        whenn()
        val exitCode = fixture.run("dev recovery open --request 142 --hours 24")

        then()
        assertEquals(0, exitCode)
        assertEquals(listOf("Open recovery on DEV for 24 hours? [y/N] "), fixture.console.questions)
        assertEquals("recovery-open" to CHANGE + ("hours" to "24"), fixture.dev.requests.last())
        assertTrue(fixture.prod.requests.isEmpty())
    }

    @Test
    fun `should close open recovery`() = runUnitTest {
        given()
        val fixture = SutFixture(EMAIL, "y")
        fixture.prod.answers("account-find", *FOUND_OPEN)
        fixture.prod.answers("recovery-close", *FOUND)

        whenn()
        val exitCode = fixture.run("prod recovery close --request 142")

        then()
        assertEquals(0, exitCode)
        assertEquals("recovery-close" to CHANGE, fixture.prod.requests.last())
        assertTrue("Recovery is closed · recorded under request 142" in fixture.console.output)
    }

    @Test
    fun `should announce recovery to the number of people that was shown`() = runUnitTest {
        given()
        val fixture = SutFixture("142", "y")
        fixture.prod.answers("recovery-count", "waiting" to "12")
        fixture.prod.answers("recovery-announce", "requested" to "12", "waiting" to "0")

        whenn()
        val exitCode = fixture.run("prod recovery announce")

        then()
        assertEquals(0, exitCode)
        assertEquals("Send the notice for 12 accounts on PRODUCTION? [y/N] ", fixture.console.questions.last())
        assertEquals("recovery-announce" to mapOf("request" to "142", "expected" to "12"), fixture.prod.requests.last())
    }

    @Test
    fun `should change nothing unless the operator confirms`() = runUnitTest {
        given()
        val commands = listOf("recovery open", "recovery close", "recovery announce")

        whenn()
        val fixtures = commands.map { command ->
            val fixture = SutFixture(*if ("announce" in command) arrayOf("n") else arrayOf(EMAIL, "n"))
            fixture.prod.answers("account-find", *FOUND_OPEN)
            fixture.prod.answers("recovery-count", "waiting" to "12")
            fixture to fixture.run("prod $command --request 142")
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertEquals("Nothing was changed.", fixture.console.errors)
            assertEquals(1, fixture.prod.requests.size)
        }
    }

    @Test
    fun `should only show what would change with --check, also from a checkout and without a request`() = runUnitTest {
        given()
        val commands = listOf("recovery open", "recovery close", "recovery announce")

        whenn()
        val fixtures = commands.map { command ->
            val fixture = SutFixture(EMAIL, allowsChanges = false)
            fixture.prod.answers("account-find", *FOUND_OPEN)
            fixture.prod.answers("recovery-count", "waiting" to "12")
            fixture to fixture.run("prod $command --check")
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(0, exitCode)
            assertTrue("Will do" in fixture.console.output && "PRODUCTION" in fixture.console.output)
            assertTrue(fixture.console.questions.isEmpty())
            assertEquals(1, fixture.prod.requests.size)
        }
    }

    @Test
    fun `should ask nothing when production can't be changed`() = runUnitTest {
        given()
        val checkout = SutFixture("142", EMAIL, "y", allowsChanges = false)
        val outdated = SutFixture("142", EMAIL, "y").apply { prod.isReady = false }

        whenn()
        val exitCodes = listOf(checkout, outdated).map { it.run("prod recovery open") }

        then()
        assertEquals(listOf(1, 1), exitCodes)
        listOf(checkout, outdated).forEach { fixture ->
            assertTrue(fixture.console.questions.isEmpty() && fixture.console.hiddenQuestions.isEmpty())
            assertTrue(fixture.prod.requests.isEmpty())
        }
    }

    @Test
    fun `should refuse a change without a valid request number`() = runUnitTest {
        given()
        val fixtures = listOf("", "0", "abc", "-1").map { SutFixture(it, EMAIL, "y") }

        whenn()
        val exitCodes = fixtures.map { it.run("prod recovery open") } +
            fixtures.map { it.run("prod recovery open --request 0") }

        then()
        assertTrue(exitCodes.all { it == 1 })
        assertTrue(fixtures.all { it.prod.requests.isEmpty() })
    }

    @Test
    fun `should stop before asking when there is nothing to change`() = runUnitTest {
        given()
        val demo = SutFixture(EMAIL, "y").apply { prod.answers("account-find", *FOUND, "state" to "demo") }
        val closed = SutFixture(EMAIL, "y").apply { prod.answers("account-find", *FOUND) }
        val nobody = SutFixture("y").apply { prod.answers("recovery-count", "waiting" to "0") }
        val unknown = SutFixture(EMAIL, "y")

        whenn()
        val exitCodes = listOf(
            demo.run("prod recovery open --request 142"),
            closed.run("prod recovery close --request 142"),
            nobody.run("prod recovery announce --request 142"),
            unknown.run("prod recovery open --request 142"),
        )

        then()
        assertEquals(listOf(1, 1, 0, 1), exitCodes)
        listOf(demo, closed, nobody, unknown).forEach { fixture ->
            assertTrue(fixture.console.questions.isEmpty())
            assertEquals(1, fixture.sentToProd().size)
        }
    }

    @Test
    fun `should not claim success when the server reads back something else`() = runUnitTest {
        given()
        val opened = SutFixture(EMAIL, "y")
        val closed = SutFixture(EMAIL, "y")
        opened.prod.answers("account-find", *FOUND)
        opened.prod.answers("recovery-open", *FOUND)
        closed.prod.answers("account-find", *FOUND_OPEN)
        closed.prod.answers("recovery-close", *FOUND_OPEN)

        whenn()
        val exitCodes = listOf(
            opened.run("prod recovery open --request 142"),
            closed.run("prod recovery close --request 142"),
        )

        then()
        assertEquals(listOf(1, 1), exitCodes)
        assertFalse("✓" in opened.console.output + closed.console.output)
    }

    @Test
    fun `should refuse hours outside 1 to 720`() = runUnitTest {
        given()
        val fixture = SutFixture(EMAIL, "y")

        whenn()
        val exitCodes = listOf("0", "721", "x").map { fixture.run("prod recovery open --request 142 --hours $it") }

        then()
        assertTrue(exitCodes.none { it == 0 })
        assertTrue(fixture.prod.requests.isEmpty())
    }
}
