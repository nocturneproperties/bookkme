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
                updateCli = mockk(),
                dev = mockDevOperations(),
                accounts = mapOf(
                    Environment.PROD to AccountOperations(Environment.PROD, Accounts(prod), console),
                    Environment.DEV to AccountOperations(Environment.DEV, Accounts(dev), console),
                ),
                legal = Environment.entries.associateWith { mockLegalOperations() },
                flags = Environment.entries.associateWith { mockFlagOperations() },
                traces = Environment.entries.associateWith { mockk() },
                events = Environment.entries.associateWith { mockEventOperations() },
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
        const val ACCOUNT_AS_SHOWN = "0f8fad5b-d9cb-469f-a165-70867728950e"
        val FOUND = arrayOf("account" to ACCOUNT, "state" to "active", "hold" to "0", "businesses" to "0")
        val FOUND_HELD = FOUND + ("hold" to "1")
        val FOUND_LEAVING = FOUND + arrayOf("state" to "deletion scheduled", "deletes_at" to OPEN_UNTIL)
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
            "businesses" to "2",
        )

        whenn()
        val exitCode = fixture.run("prod account find")

        then()
        assertEquals(0, exitCode)
        assertTrue(
            "deletion scheduled for 27 Dec 2026, 14:05 UTC · on hold · recovery closed · owns 2 businesses" in
                fixture.console.output,
        )
        assertTrue(ACCOUNT_AS_SHOWN in fixture.console.output)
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

    @Test
    fun `should show every state of an account at once`() = runUnitTest {
        given()
        val leavingDemo = SutFixture(EMAIL)
        val erased = SutFixture(EMAIL)
        leavingDemo.prod.answers("account-find", *FOUND, "state" to "demo", "deletes_at" to OPEN_UNTIL)
        erased.prod.answers("account-find", *FOUND, "state" to "erasure requested", "businesses" to "1")

        whenn()
        val exitCodes = listOf(leavingDemo, erased).map { it.run("prod account find") }

        then()
        assertEquals(listOf(0, 0), exitCodes)
        assertTrue("· demo · deletion scheduled for 27 Dec 2026, 14:05 UTC ·" in leavingDemo.console.output)
        assertTrue("· owns no business" in leavingDemo.console.output)
        assertTrue("· erasure requested · no hold ·" in erased.console.output)
        assertTrue("· owns 1 business" in erased.console.output)
    }

    @Test
    fun `should put an account on hold after asking about production`() = runUnitTest {
        given()
        val fixture = SutFixture("142", EMAIL, "y")
        fixture.prod.answers("account-find", *FOUND)
        fixture.prod.answers("account-hold", *FOUND_HELD)

        whenn()
        val exitCode = fixture.run("prod account hold")

        then()
        assertEquals(0, exitCode)
        assertEquals("Put the account on hold on PRODUCTION? [y/N] ", fixture.console.questions.last())
        assertEquals("account-hold" to CHANGE, fixture.prod.requests.last())
        assertTrue("The account is on hold · recorded under request 142" in fixture.console.output)
        assertFalse(EMAIL in fixture.console.output)
    }

    @Test
    fun `should lift a hold`() = runUnitTest {
        given()
        val fixture = SutFixture(EMAIL, "y")
        fixture.dev.answers("account-find", *FOUND_HELD)
        fixture.dev.answers("account-release", *FOUND)

        whenn()
        val exitCode = fixture.run("dev account release --request 142")

        then()
        assertEquals(0, exitCode)
        assertEquals(listOf("Lift the hold on DEV? [y/N] "), fixture.console.questions)
        assertEquals("account-release" to CHANGE, fixture.dev.requests.last())
        assertTrue("The hold is lifted · recorded under request 142" in fixture.console.output)
        assertFalse("deletion" in fixture.console.output)
        assertTrue(fixture.prod.requests.isEmpty())
    }

    @Test
    fun `should warn that lifting a hold lets a scheduled deletion go on`() = runUnitTest {
        given()
        val fixture = SutFixture(EMAIL)
        fixture.prod.answers("account-find", *FOUND_HELD, "state" to "deletion scheduled", "deletes_at" to OPEN_UNTIL)

        whenn()
        val exitCode = fixture.run("prod account release --check")

        then()
        assertEquals(0, exitCode)
        assertTrue(
            "The scheduled deletion goes on: the account is erased on 27 Dec 2026, 14:05 UTC, " +
                "or within the hour if that has passed." in fixture.console.output,
        )
    }

    @Test
    fun `should request an erasure once the account id is typed again`() = runUnitTest {
        given()
        val fixture = SutFixture("142", EMAIL, " ${ACCOUNT_AS_SHOWN.uppercase()} ")
        fixture.prod.answers("account-find", *FOUND, "businesses" to "2")
        fixture.prod.answers("account-erase-now", "requested" to "1")

        whenn()
        val exitCode = fixture.run("prod account erase --now")

        then()
        assertEquals(0, exitCode)
        assertTrue("Type the account id to erase it on PRODUCTION" in fixture.console.questions.last())
        assertTrue("and the 2 businesses it owns" in fixture.console.output)
        assertEquals("account-erase-now" to CHANGE + ("businesses" to "2"), fixture.prod.requests.last())
        assertTrue("The erasure is requested · recorded under request 142" in fixture.console.output)
        assertFalse(EMAIL in fixture.console.output)
    }

    @Test
    fun `should erase nothing unless exactly the shown id is typed`() = runUnitTest {
        given()
        val answers = listOf("y", "yes", "", ACCOUNT_AS_SHOWN.dropLast(1), ACCOUNT_AS_SHOWN.replace("0f", "1f"))

        whenn()
        val fixtures = answers.map { answer ->
            val fixture = SutFixture(EMAIL, answer)
            fixture.prod.answers("account-find", *FOUND)
            fixture to fixture.run("prod account erase --now --request 142")
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertEquals("That isn't the id of the account. Nothing was changed.", fixture.console.errors)
            assertEquals(listOf("account-find"), fixture.sentToProd())
        }
    }

    @Test
    fun `should refuse to erase an account on hold until the hold is lifted`() = runUnitTest {
        given()
        val fixtures = List(2) { SutFixture(EMAIL, ACCOUNT_AS_SHOWN) }
        fixtures.forEach { it.prod.answers("account-find", *FOUND_HELD) }

        whenn()
        val exitCodes = listOf(
            fixtures[0].run("prod account erase --request 142"),
            fixtures[1].run("prod account erase --now --request 142"),
        )

        then()
        assertEquals(listOf(1, 1), exitCodes)
        fixtures.forEach { fixture ->
            assertTrue("on hold" in fixture.console.errors && "account release" in fixture.console.errors)
            assertTrue(fixture.console.questions.isEmpty())
            assertEquals(listOf("account-find"), fixture.sentToProd())
        }
    }

    @Test
    fun `should schedule an erasure in 7 days after asking about production`() = runUnitTest {
        given()
        val fixture = SutFixture("142", EMAIL, "y")
        fixture.prod.answers("account-find", *FOUND, "businesses" to "1")
        fixture.prod.answers("account-erase", *FOUND, "state" to "deletion requested")

        whenn()
        val exitCode = fixture.run("prod account erase")

        then()
        assertEquals(0, exitCode)
        assertEquals("Erase the account on PRODUCTION in 7 days? [y/N] ", fixture.console.questions.last())
        assertTrue("and the business it owns" in fixture.console.output)
        assertFalse("can't be undone" in fixture.console.output)
        assertEquals("account-erase" to CHANGE, fixture.prod.requests.last())
        assertTrue("The erasure in 7 days is requested · recorded under request 142" in fixture.console.output)
        assertTrue("bookkme prod account keep" in fixture.console.output)
        assertFalse(EMAIL in fixture.console.output)
    }

    @Test
    fun `should point to --now when the deletion is already scheduled, and erase at once with it`() = runUnitTest {
        given()
        val scheduled = SutFixture(EMAIL, "y")
        val now = SutFixture(EMAIL, ACCOUNT_AS_SHOWN)
        scheduled.prod.answers("account-find", *FOUND_LEAVING)
        now.prod.answers("account-find", *FOUND_LEAVING)
        now.prod.answers("account-erase-now", "requested" to "1")

        whenn()
        val exitCodes = listOf(
            scheduled.run("prod account erase --request 142"),
            now.run("prod account erase --now --request 142"),
        )

        then()
        assertEquals(listOf(1, 0), exitCodes)
        assertTrue("27 Dec 2026, 14:05 UTC" in scheduled.console.errors && "--now" in scheduled.console.errors)
        assertEquals("account-erase-now", now.sentToProd().last())
    }

    @Test
    fun `should cancel a scheduled deletion, also one of an account on hold`() = runUnitTest {
        given()
        val fixture = SutFixture("142", EMAIL, "y")
        val held = SutFixture(EMAIL, "y")
        fixture.prod.answers("account-find", *FOUND_LEAVING)
        fixture.prod.answers("account-keep", *FOUND_LEAVING, "state" to "cancellation requested")
        held.dev.answers("account-find", *FOUND_LEAVING, "hold" to "1")
        held.dev.answers("account-keep", *FOUND_HELD)

        whenn()
        val exitCodes = listOf(fixture.run("prod account keep"), held.run("dev account keep --request 142"))

        then()
        assertEquals(listOf(0, 0), exitCodes)
        assertEquals("Cancel the deletion on PRODUCTION? [y/N] ", fixture.console.questions.last())
        assertTrue("cancel the deletion scheduled for 27 Dec 2026, 14:05 UTC" in fixture.console.output)
        assertEquals("account-keep" to CHANGE, fixture.prod.requests.last())
        assertTrue("The cancellation is requested · recorded under request 142" in fixture.console.output)
        assertEquals("account-keep" to CHANGE, held.dev.requests.last())
    }

    @Test
    fun `should cancel an erasure the server hasn't scheduled yet`() = runUnitTest {
        given()
        val fixture = SutFixture(EMAIL, "y")
        fixture.prod.answers("account-find", *FOUND, "state" to "deletion requested")
        fixture.prod.answers("account-keep", *FOUND)

        whenn()
        val exitCode = fixture.run("prod account keep --request 142")

        then()
        assertEquals(0, exitCode)
        assertTrue("cancel the deletion that was just requested" in fixture.console.output)
        assertTrue("✓" in fixture.console.output)
    }

    @Test
    fun `should show the account and nothing more when a hold or erasure has nothing to change`() = runUnitTest {
        given()
        val erasing = arrayOf(*FOUND, "state" to "erasure requested")
        val refusals = listOf(
            "hold" to FOUND_HELD,
            "release" to FOUND,
            "erase" to erasing,
            "erase --now" to erasing,
            "keep" to erasing,
            "hold --check" to erasing,
            "hold" to FOUND + ("state" to "deletion requested"),
            "erase --check" to FOUND + ("state" to "deletion requested"),
            "erase" to FOUND_LEAVING,
            "erase " to FOUND + ("state" to "cancellation requested"),
            "keep --check" to FOUND,
            "keep " to arrayOf(*FOUND_LEAVING, "state" to "cancellation requested"),
        )

        whenn()
        val fixtures = refusals.map { (command, found) ->
            val fixture = SutFixture(EMAIL, "y")
            fixture.prod.answers("account-find", *found)
            fixture to fixture.run("prod account ${command.trim()} --request 142")
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue("Nothing was changed." in fixture.console.errors)
            assertTrue(fixture.console.questions.isEmpty())
            assertEquals(1, fixture.prod.requests.size)
        }
    }

    @Test
    fun `should change no hold or deletion unless the operator confirms`() = runUnitTest {
        given()
        val held = SutFixture(EMAIL, "n").apply { prod.answers("account-find", *FOUND) }
        val released = SutFixture(EMAIL, "n").apply { prod.answers("account-find", *FOUND_HELD) }
        val erased = SutFixture(EMAIL, "n").apply { prod.answers("account-find", *FOUND) }
        val kept = SutFixture(EMAIL, "n").apply { prod.answers("account-find", *FOUND_LEAVING) }

        whenn()
        val exitCodes = listOf(
            held.run("prod account hold --request 142"),
            released.run("prod account release --request 142"),
            erased.run("prod account erase --request 142"),
            kept.run("prod account keep --request 142"),
        )

        then()
        assertEquals(listOf(1, 1, 1, 1), exitCodes)
        listOf(held, released, erased, kept).forEach { fixture ->
            assertEquals("Nothing was changed.", fixture.console.errors)
            assertEquals(1, fixture.prod.requests.size)
        }
    }

    @Test
    fun `should only show a hold, release, erasure or cancellation with --check, also from a checkout`() = runUnitTest {
        given()
        val accounts = mapOf(
            "hold" to FOUND,
            "release" to FOUND_HELD,
            "erase" to FOUND,
            "erase --now" to FOUND,
            "keep" to FOUND_LEAVING,
        )

        whenn()
        val checks = accounts.map { (command, found) ->
            val fixture = SutFixture(EMAIL, allowsChanges = false).apply { prod.answers("account-find", *found) }
            fixture to fixture.run("prod account $command --check")
        }
        val changes = accounts.keys.map { command ->
            val fixture = SutFixture("142", EMAIL, "y", allowsChanges = false)
            fixture to fixture.run("prod account $command")
        }

        then()
        checks.forEach { (fixture, exitCode) ->
            assertEquals(0, exitCode)
            assertTrue("Will do" in fixture.console.output && "PRODUCTION" in fixture.console.output)
            assertTrue(fixture.console.questions.isEmpty())
            assertEquals(1, fixture.prod.requests.size)
        }
        changes.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue(fixture.console.questions.isEmpty() && fixture.prod.requests.isEmpty())
        }
    }

    @Test
    fun `should not claim a hold, release or erasure that the server doesn't read back`() = runUnitTest {
        given()
        val held = SutFixture(EMAIL, "y")
        val released = SutFixture(EMAIL, "y")
        val erased = SutFixture(EMAIL, ACCOUNT_AS_SHOWN)
        val scheduled = SutFixture(EMAIL, "y")
        val kept = SutFixture(EMAIL, "y")
        held.prod.answers("account-find", *FOUND)
        held.prod.answers("account-hold", *FOUND)
        released.prod.answers("account-find", *FOUND_HELD)
        released.prod.answers("account-release", *FOUND_HELD)
        erased.prod.answers("account-find", *FOUND)
        erased.prod.answers("account-erase-now", "requested" to "0")
        scheduled.prod.answers("account-find", *FOUND)
        scheduled.prod.answers("account-erase", *FOUND)
        kept.prod.answers("account-find", *FOUND_LEAVING)
        kept.prod.answers("account-keep", *FOUND_LEAVING)

        whenn()
        val exitCodes = listOf(
            held.run("prod account hold --request 142"),
            released.run("prod account release --request 142"),
            erased.run("prod account erase --now --request 142"),
            scheduled.run("prod account erase --request 142"),
            kept.run("prod account keep --request 142"),
        )

        then()
        assertEquals(listOf(1, 1, 1, 1, 1), exitCodes)
        assertFalse(listOf(held, released, erased, scheduled, kept).any { "✓" in it.console.output })
    }

    @Test
    fun `should not guess when the server doesn't say how many businesses an account owns`() = runUnitTest {
        given()
        val fixture = SutFixture(EMAIL, ACCOUNT_AS_SHOWN)
        fixture.prod.answers("account-find", "account" to ACCOUNT, "state" to "active", "hold" to "0")

        whenn()
        val exitCode = fixture.run("prod account erase --request 142")

        then()
        assertEquals(1, exitCode)
        assertEquals(listOf("account-find"), fixture.sentToProd())
    }
}
