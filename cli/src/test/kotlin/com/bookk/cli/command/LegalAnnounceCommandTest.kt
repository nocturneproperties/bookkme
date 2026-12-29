package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.access.FakeOperationsServer
import com.bookk.cli.legal.LegalDocuments
import com.bookk.cli.legal.LegalOperations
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

internal class LegalAnnounceCommandTest {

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
                    Environment.PROD to unusedAccountOperations(),
                    Environment.DEV to unusedAccountOperations(),
                ),
                flags = Environment.entries.associateWith { mockFlagOperations() },
                traces = Environment.entries.associateWith { mockk() },
                events = Environment.entries.associateWith { mockEventOperations() },
                legal = mapOf(
                    Environment.PROD to legalOperations(Environment.PROD, prod),
                    Environment.DEV to legalOperations(Environment.DEV, dev),
                ),
            ),
        )

        init {
            listOf(prod, dev).forEach { server ->
                server.answers("legal-announcement", *PUBLISHED)
                server.answers("legal-announce", "marked" to "1240", "waiting" to "1240")
            }
        }

        private fun legalOperations(environment: Environment, server: FakeOperationsServer): LegalOperations {
            return LegalOperations(environment, LegalDocuments(server), mockk(), console)
        }

        fun announce(options: String = "--request 142", environment: String = "prod", document: String = "dpa"): Int {
            val command = listOf(environment, "legal", "announce", document, "2027-03-01")
            return sut.run(command + options.split(" ").filter(String::isNotEmpty))
        }

        fun sentToProd(): List<String> {
            return prod.requests.map { it.first }
        }
    }

    private companion object {
        const val DAY_SECONDS = 86_400
        val CHANGES = arrayOf("New hosting provider: Example's Cloud.", "Новий постачальник хостингу.", "Nowy hosting.")
        val CHANGE_FIELDS = listOf("change_en", "change_uk", "change_pl").zip(CHANGES).toMap()
        val VERSION = mapOf("document" to "DATA_PROCESSING_AGREEMENT", "version" to "2027-03-01")
        val PUBLISHED = arrayOf(
            "effective" to "1803859200",
            "seconds_left" to "${40 * DAY_SECONDS}",
            "marked" to "0",
            "waiting" to "0",
            "accounts" to "1240",
            "email" to "1180",
            "email_unsure" to "35",
            "push" to "900",
            "telegram" to "36",
            "unreached" to "24",
        )
    }

    @Test
    fun `should show whom the notice reaches and mark exactly those accounts after asking`() = runUnitTest {
        given()
        val fixture = SutFixture("142", *CHANGES, "y")

        whenn()
        val exitCode = fixture.announce(options = "")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals("legal-announcement" to VERSION, fixture.prod.requests.first())
        assertEquals(
            "legal-announce" to VERSION + CHANGE_FIELDS + mapOf("request" to "142", "expected" to "1240"),
            fixture.prod.requests.last(),
        )
        val shown = listOf("1 Mar 2027, 00:00 UTC", "1240 accounts", "1180", "35", "900", "36", "24", "within a day")
        (shown + CHANGES).forEach { assertTrue(it in fixture.console.output) { "$it: ${fixture.console.output}" } }
        assertTrue("on PRODUCTION?" in fixture.console.questions.last())
        assertTrue("recorded under request 142" in fixture.console.output)
        assertFalse("Warning" in fixture.console.output)
    }

    @Test
    fun `should announce on dev only`() = runUnitTest {
        given()
        val fixture = SutFixture(*CHANGES, "y")

        whenn()
        val exitCode = fixture.announce(environment = "dev")

        then()
        assertEquals(0, exitCode)
        assertEquals(listOf("legal-announcement", "legal-announce"), fixture.dev.requests.map { it.first })
        assertTrue(fixture.prod.requests.isEmpty())
    }

    @Test
    fun `should announce nothing unless the operator confirms`() = runUnitTest {
        given()
        val fixture = SutFixture(*CHANGES, "n")

        whenn()
        val exitCode = fixture.announce()

        then()
        assertEquals(1, exitCode)
        assertEquals("Not confirmed. Nothing was changed.", fixture.console.errors)
        assertEquals(listOf("legal-announcement"), fixture.sentToProd())
    }

    @Test
    fun `should only show what would change with --check, also from a checkout`() = runUnitTest {
        given()
        val checked = SutFixture(allowsChanges = false)
        val announced = SutFixture("142", "y", allowsChanges = false)

        whenn()
        val exitCodes = listOf(checked.announce("--check"), announced.announce(options = ""))

        then()
        assertEquals(listOf(0, 1), exitCodes)
        assertTrue("Will do" in checked.console.output && "PRODUCTION" in checked.console.output)
        assertEquals(listOf("legal-announcement"), checked.sentToProd())
        assertTrue(checked.console.questions.isEmpty() && announced.console.questions.isEmpty())
        assertTrue(announced.prod.requests.isEmpty())
    }

    @Test
    fun `should show how many accounts are still marked and never announce a version twice`() = runUnitTest {
        given()
        val announced = arrayOf(*PUBLISHED, "announced" to "1800403200", "waiting" to "90")
        val sending = SutFixture().apply { prod.answers("legal-announcement", *announced, "marked" to "25") }
        val finished = SutFixture().apply { prod.answers("legal-announcement", *announced) }
        val again = SutFixture("y").apply { prod.answers("legal-announcement", *announced) }

        whenn()
        val exitCodes = listOf(sending.announce("--check"), finished.announce("--check"), again.announce())

        then()
        assertEquals(listOf(0, 0, 1), exitCodes)
        assertTrue("announced 20 Jan 2027" in sending.console.output) { sending.console.output }
        assertTrue("25 accounts still marked" in sending.console.output) { sending.console.output }
        assertTrue("every notice is queued" in finished.console.output) { finished.console.output }
        assertFalse("Will do" in sending.console.output + finished.console.output)
        assertTrue("already announced" in again.console.errors && "Nothing was changed." in again.console.errors)
        assertEquals(listOf("legal-announcement"), again.sentToProd())
    }

    @Test
    fun `should refuse a version that isn't published or is already in effect`() = runUnitTest {
        given()
        val unpublished = PUBLISHED.filterNot { (name, _) -> name in setOf("effective", "seconds_left") }
        val answers = mapOf(
            "isn't published" to unpublished.toTypedArray(),
            "already in effect" to arrayOf(*PUBLISHED, "seconds_left" to "0"),
        )

        whenn()
        val fixtures = answers.map { (message, answer) ->
            val fixture = SutFixture("y").apply { prod.answers("legal-announcement", *answer) }
            Triple(fixture, message, fixture.announce())
        }

        then()
        fixtures.forEach { (fixture, message, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue(message in fixture.console.errors) { fixture.console.errors }
            assertTrue("Nothing was changed." in fixture.console.errors)
            assertTrue(fixture.console.questions.isEmpty())
            assertEquals(listOf("legal-announcement"), fixture.sentToProd())
        }
    }

    @Test
    fun `should make the operator type the version when the last person gets less than 15 days`() = runUnitTest {
        given()
        val almost = arrayOf(*PUBLISHED, "seconds_left" to "${15 * DAY_SECONDS}")
        val enough = arrayOf(*PUBLISHED, "seconds_left" to "${16 * DAY_SECONDS}")
        val fixtures = mapOf(
            SutFixture(*CHANGES, "y") to almost,
            SutFixture(*CHANGES, "2027-03-01") to almost,
            SutFixture(*CHANGES, "y") to enough,
            SutFixture(*CHANGES, "y") to arrayOf(*enough, "waiting" to "1240"),
        )

        whenn()
        val exitCodes = fixtures.map { (fixture, answer) ->
            fixture.prod.answers("legal-announcement", *answer)
            fixture.announce()
        }

        then()
        assertEquals(listOf(1, 0, 0, 1), exitCodes)
        assertEquals(
            listOf(true, true, false, true),
            fixtures.keys.map { "Warning" in it.console.output && "15 days" in it.console.output },
        )
        assertTrue("about 2 days" in fixtures.keys.last().console.output) { fixtures.keys.last().console.output }
        assertEquals("Not confirmed. Nothing was changed.", fixtures.keys.first().console.errors)
    }

    @Test
    fun `should announce no document without saying what changed in every language`() = runUnitTest {
        given()
        val invalid = listOf(" ", "x".repeat(401), "two\tcolumns")
        val documents = listOf("privacy", "terms", "dpa")

        whenn()
        val fixtures = documents.flatMap { document ->
            invalid.map { text ->
                val fixture = SutFixture(*CHANGES.take(2).toTypedArray(), text, "y")
                fixture to fixture.announce(document = document)
            }
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue("in Polish" in fixture.console.errors) { fixture.console.errors }
            assertTrue("Nobody was marked" in fixture.console.errors)
            assertEquals(listOf("legal-announcement"), fixture.sentToProd())
        }
    }

    @Test
    fun `should do nothing when the version concerns nobody`() = runUnitTest {
        given()
        val fixture = SutFixture("y")
        fixture.prod.answers("legal-announcement", *PUBLISHED, "accounts" to "0")

        whenn()
        val exitCode = fixture.announce()

        then()
        assertEquals(0, exitCode)
        assertTrue("Will do    nothing" in fixture.console.output) { fixture.console.output }
        assertEquals(listOf("legal-announcement"), fixture.sentToProd())
    }

    @Test
    fun `should not claim success when the server says something else`() = runUnitTest {
        given()
        val fixture = SutFixture(*CHANGES, "y")
        fixture.prod.answers("legal-announce", "marked" to "3", "waiting" to "3")

        whenn()
        val exitCode = fixture.announce()

        then()
        assertEquals(1, exitCode)
        assertFalse("✓" in fixture.console.output)
    }

    @Test
    fun `should refuse a command that isn't complete or valid`() = runUnitTest {
        given()
        val commands = listOf(
            listOf("cookies", "1"),
            listOf("privacy"),
            listOf("privacy", "../1"),
            listOf("privacy", "1", "--request", "x"),
        )

        whenn()
        val fixtures = commands.map { command ->
            val fixture = SutFixture("142", "y")
            fixture to fixture.sut.run(listOf("prod", "legal", "announce") + command)
        }

        then()
        fixtures.zip(commands).forEach { (outcome, command) ->
            val (fixture, exitCode) = outcome
            assertTrue(exitCode != 0) { "$command" }
            assertTrue(fixture.prod.requests.isEmpty() && fixture.console.questions.isEmpty())
        }
    }
}
