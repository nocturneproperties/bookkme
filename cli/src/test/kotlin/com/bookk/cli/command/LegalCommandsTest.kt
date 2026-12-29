package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.access.FakeOperationsServer
import com.bookk.cli.legal.LegalDocuments
import com.bookk.cli.legal.LegalOperations
import com.bookk.cli.legal.LegalPages
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.FakeConsole
import com.bookk.cli.system.Programs
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class LegalCommandsTest {

    private class SutFixture(vararg answers: String, allowsChanges: Boolean = true) {
        val console = FakeConsole(answers.toList())
        val prod = FakeOperationsServer(allowsChanges)
        val dev = FakeOperationsServer()
        val pages = mutableMapOf<String, String?>()
        private val programs = mockk<Programs> {
            every { read(any(), any()) } answers {
                val address = firstArg<List<String>>().last()
                if (address in pages) pages[address] else "$SHELL\n200"
            }
        }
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
            ADDRESSES.forEach { pages[it] = livePage(it) }
            listOf(prod, dev).forEach { server ->
                server.answers("legal-check", *UNPUBLISHED)
                server.answers("legal-publish", "url" to ADDRESSES.first(), "effective" to EFFECTIVE)
                server.answers("legal-announcement", *ANNOUNCEABLE)
                server.answers("legal-announce", "marked" to "1240", "waiting" to "1240")
            }
        }

        private fun legalOperations(environment: Environment, server: FakeOperationsServer): LegalOperations {
            return LegalOperations(environment, LegalDocuments(server), LegalPages(programs), console)
        }

        fun publish(options: String = "--request 142", environment: String = "prod"): Int {
            val command = listOf(environment, "legal", "publish", "privacy", "2027-03-01")
            val effective = listOf("--effective", "2027-03-01 00:00:00")
            return sut.run(command + effective + options.split(" ").filter(String::isNotEmpty))
        }

        fun sentToProd(): List<String> {
            return prod.requests.map { it.first }
        }
    }

    private companion object {
        const val EFFECTIVE = "1803859200"
        const val SHELL = "<html><head><title>BookkMe</title></head></html>"
        val ADDRESSES = listOf("", "/uk", "/pl").map { "https://bookkme.com$it/privacy/2027-03-01" }
        val VERSION = mapOf("document" to "PRIVACY_POLICY", "version" to "2027-03-01", "effective" to EFFECTIVE)
        val UNPUBLISHED = arrayOf(
            "in_effect" to "2027-01-01",
            "published" to "0",
            "at_once" to "0",
            "superseded" to "0",
        )

        const val DAY_SECONDS = 86_400
        val CHANGES = arrayOf("New hosting provider: Example's Cloud.", "Новий постачальник хостингу.", "Nowy hosting.")
        val CHANGE_FIELDS = listOf("change_en", "change_uk", "change_pl").zip(CHANGES).toMap()
        const val ANNOUNCE_COMMAND = "bookkme prod legal announce privacy 2027-03-01"
        val ANNOUNCEABLE = arrayOf(
            "effective" to EFFECTIVE,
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

        fun livePage(address: String): String {
            return "<head>\n<link href=\"$address\" data-head-tag=\"\" rel=\"canonical\">\n</head>\n200"
        }
    }

    @Test
    fun `should publish a version whose page is live in every language, after asking about production`() = runUnitTest {
        given()
        val fixture = SutFixture("142", "y", *CHANGES, "n")

        whenn()
        val exitCode = fixture.publish(options = "")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals("legal-check" to VERSION, fixture.prod.requests.first())
        assertEquals(
            "legal-publish" to VERSION + mapOf("url" to ADDRESSES.first(), "request" to "142"),
            fixture.prod.requests[1],
        )
        assertTrue("Publish it on PRODUCTION?" in fixture.console.questions[1])
        assertTrue("1 Mar 2027, 00:00 UTC" in fixture.console.output)
        assertTrue("2027-01-01 in effect" in fixture.console.output)
        assertTrue(ADDRESSES.first() in fixture.console.output)
        assertTrue("recorded under request 142" in fixture.console.output)
        assertFalse("Warning" in fixture.console.output)
    }

    @Test
    fun `should publish on dev only`() = runUnitTest {
        given()
        val fixture = SutFixture("y", *CHANGES, "n")

        whenn()
        val exitCode = fixture.publish(environment = "dev")

        then()
        assertEquals(0, exitCode)
        assertEquals(
            listOf("legal-check", "legal-publish", "legal-announcement"),
            fixture.dev.requests.map { it.first },
        )
        assertTrue("bookkme dev legal announce privacy 2027-03-01" in fixture.console.output)
        assertTrue(fixture.prod.requests.isEmpty())
    }

    @Test
    fun `should announce the published version under the same request when the operator agrees`() = runUnitTest {
        given()
        val fixture = SutFixture("142", "y", *CHANGES, "y")

        whenn()
        val exitCode = fixture.publish(options = "")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals(
            listOf("legal-check", "legal-publish", "legal-announcement", "legal-announce"),
            fixture.sentToProd(),
        )
        val announced = mapOf("document" to "PRIVACY_POLICY", "version" to "2027-03-01")
        assertEquals(
            announced + CHANGE_FIELDS + mapOf("request" to "142", "expected" to "1240"),
            fixture.prod.requests.last().second,
        )
        assertEquals(6, fixture.console.questions.size)
        assertTrue("Announce it now to 1240 accounts on PRODUCTION?" in fixture.console.questions.last())
        assertTrue("1240 accounts will get the notice" in fixture.console.output)
        assertFalse("Not announced" in fixture.console.output)
    }

    @Test
    fun `should leave the version published and name the command when the operator announces it later`() = runUnitTest {
        given()
        val shortNotice = arrayOf(*ANNOUNCEABLE, "seconds_left" to "$DAY_SECONDS")
        val declined = SutFixture("y", *CHANGES, "n")
        val mistyped = SutFixture("y", *CHANGES, "y").apply { prod.answers("legal-announcement", *shortNotice) }

        whenn()
        val exitCodes = listOf(declined, mistyped).map { it.publish() }

        then()
        assertEquals(listOf(0, 0), exitCodes)
        listOf(declined, mistyped).forEach { fixture ->
            assertEquals(listOf("legal-check", "legal-publish", "legal-announcement"), fixture.sentToProd())
            assertTrue(ANNOUNCE_COMMAND in fixture.console.output) { fixture.console.output }
            assertTrue("Not announced" in fixture.console.output)
            assertTrue(fixture.console.errors.isEmpty()) { fixture.console.errors }
        }
        assertTrue("Type the version" in mistyped.console.questions.last())
    }

    @Test
    fun `should name the announce command before anything about the announcement can fail`() = runUnitTest {
        given()
        val fixture = SutFixture("y", "y")
        fixture.prod.answers("legal-announcement", "effective" to EFFECTIVE)

        whenn()
        val exitCode = fixture.publish()

        then()
        assertEquals(1, exitCode)
        assertTrue("is published · recorded under request 142" in fixture.console.output)
        assertTrue(ANNOUNCE_COMMAND in fixture.console.output)
        assertFalse("Nothing was changed" in fixture.console.errors)
    }

    @Test
    fun `should not offer to announce a version that applies at once or concerns nobody`() = runUnitTest {
        given()
        val atOnce = SutFixture("y", "y").apply { prod.answers("legal-check", *UNPUBLISHED, "at_once" to "1") }
        val nobody = SutFixture("y", "y").apply { prod.answers("legal-announcement", *ANNOUNCEABLE, "accounts" to "0") }

        whenn()
        val exitCodes = listOf(atOnce, nobody).map { it.publish() }

        then()
        assertEquals(listOf(0, 0), exitCodes)
        assertEquals(listOf("legal-check", "legal-publish"), atOnce.sentToProd())
        assertFalse(ANNOUNCE_COMMAND in atOnce.console.output)
        assertEquals("legal-announcement", nobody.sentToProd().last())
        assertEquals(listOf(1, 1), listOf(atOnce, nobody).map { it.console.questions.size })
    }

    @Test
    fun `should know each document by the name of its page`() = runUnitTest {
        given()
        val documents = mapOf(
            "privacy" to "PRIVACY_POLICY",
            "terms" to "TERMS_OF_SERVICE",
            "dpa" to "DATA_PROCESSING_AGREEMENT",
        )

        whenn()
        val sent = documents.keys.map { word ->
            val fixture = SutFixture()
            fixture.sut.run(
                listOf("prod", "legal", "publish", word, "1", "--effective", "2027-03-01 00:00:00", "--check"),
            )
            fixture.prod.requests.single().second["document"]
        }

        then()
        assertEquals(documents.values.toList(), sent)
    }

    @Test
    fun `should refuse a version whose page is missing in any language and name it`() = runUnitTest {
        given()
        val anotherVersion = livePage("https://bookkme.com/pl/privacy/2027-01-01")
        val missing = listOf("$SHELL\n200", "\n404", "\n503", anotherVersion)

        whenn()
        val fixtures = missing.map { answer ->
            val fixture = SutFixture("y")
            fixture.pages[ADDRESSES.last()] = answer
            fixture to fixture.publish()
        }

        then()
        fixtures.forEach { (fixture, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue("isn't live in Polish" in fixture.console.errors) { fixture.console.errors }
            assertTrue(ADDRESSES.last() in fixture.console.errors)
            assertFalse("English" in fixture.console.errors || "Ukrainian" in fixture.console.errors)
            assertTrue("Nothing was changed." in fixture.console.errors)
            assertTrue(fixture.console.questions.isEmpty())
            assertEquals(listOf("legal-check"), fixture.sentToProd())
        }
    }

    @Test
    fun `should not call a page missing when the site can't be reached`() = runUnitTest {
        given()
        val fixture = SutFixture("y")
        fixture.pages[ADDRESSES[1]] = null

        whenn()
        val exitCode = fixture.publish()

        then()
        assertEquals(1, exitCode)
        assertTrue("Can't reach ${ADDRESSES[1]}" in fixture.console.errors)
        assertEquals(listOf("legal-check"), fixture.sentToProd())
    }

    @Test
    fun `should refuse a version that is already published or would never apply`() = runUnitTest {
        given()
        val refusals = mapOf("published" to "already published", "superseded" to "never apply")

        whenn()
        val fixtures = refusals.map { (field, message) ->
            val fixture = SutFixture("y")
            fixture.prod.answers("legal-check", *UNPUBLISHED, field to "1")
            Triple(fixture, message, fixture.publish())
        }

        then()
        fixtures.forEach { (fixture, message, exitCode) ->
            assertEquals(1, exitCode)
            assertTrue(message in fixture.console.errors && "Nothing was changed." in fixture.console.errors)
            assertTrue(fixture.console.questions.isEmpty())
            assertEquals(listOf("legal-check"), fixture.sentToProd())
        }
    }

    @Test
    fun `should warn when the version applies as soon as it is published`() = runUnitTest {
        given()
        val privacy = SutFixture("n").apply { prod.answers("legal-check", *UNPUBLISHED, "at_once" to "1") }
        val agreement = SutFixture().apply { prod.answers("legal-check", *UNPUBLISHED, "at_once" to "1") }
        listOf("", "/uk", "/pl").map { "https://bookkme.com$it/dpa/1" }.forEach { agreement.pages[it] = livePage(it) }

        whenn()
        privacy.publish()
        agreement.sut.run("prod legal publish dpa 1 --check --effective".split(" ") + "2020-01-01 00:00:00")

        then()
        assertTrue("Warning    That is now or in the past" in privacy.console.output)
        assertTrue("sign-up" in privacy.console.output)
        assertTrue("creating a business" in agreement.console.output) { agreement.console.errors }
        assertFalse("sign-up" in agreement.console.output)
    }

    @Test
    fun `should say when no version is in effect yet`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.prod.answers("legal-check", *UNPUBLISHED.drop(1).toTypedArray())

        whenn()
        val exitCode = fixture.publish("--check")

        then()
        assertEquals(0, exitCode)
        assertTrue("no version in effect" in fixture.console.output)
    }

    @Test
    fun `should publish nothing unless the operator confirms`() = runUnitTest {
        given()
        val fixture = SutFixture("n")

        whenn()
        val exitCode = fixture.publish()

        then()
        assertEquals(1, exitCode)
        assertEquals("Nothing was changed.", fixture.console.errors)
        assertEquals(listOf("legal-check"), fixture.sentToProd())
    }

    @Test
    fun `should only show what would change with --check, also from a checkout`() = runUnitTest {
        given()
        val checked = SutFixture(allowsChanges = false)
        val published = SutFixture("142", "y", allowsChanges = false)

        whenn()
        val exitCodes = listOf(checked.publish("--check"), published.publish(options = ""))

        then()
        assertEquals(listOf(0, 1), exitCodes)
        assertTrue("Will do" in checked.console.output && "PRODUCTION" in checked.console.output)
        assertEquals(listOf("legal-check"), checked.sentToProd())
        assertTrue(checked.console.questions.isEmpty() && published.console.questions.isEmpty())
        assertTrue(published.prod.requests.isEmpty())
    }

    @Test
    fun `should not claim success when the server reads back something else`() = runUnitTest {
        given()
        val anotherTime = SutFixture("y")
        val anotherPage = SutFixture("y")
        anotherTime.prod.answers("legal-publish", "url" to ADDRESSES.first(), "effective" to "1")
        anotherPage.prod.answers("legal-publish", "url" to ADDRESSES.last(), "effective" to EFFECTIVE)

        whenn()
        val exitCodes = listOf(anotherTime, anotherPage).map { it.publish() }

        then()
        assertEquals(listOf(1, 1), exitCodes)
        assertFalse("✓" in anotherTime.console.output + anotherPage.console.output)
    }

    @Test
    fun `should refuse a command that isn't complete or valid`() = runUnitTest {
        given()
        val time = listOf("--effective", "2027-03-01 00:00:00")
        val commands = listOf(
            listOf("cookies", "1") + time,
            listOf("privacy") + time,
            listOf("privacy", "../1") + time,
            listOf("privacy", "x".repeat(33)) + time,
            listOf("privacy", "1"),
            listOf("privacy", "1", "--effective", "2027-03-01"),
            listOf("privacy", "1", "--effective", "tomorrow"),
        )

        whenn()
        val fixtures = commands.map { command ->
            val fixture = SutFixture("142", "y")
            fixture to fixture.sut.run(listOf("prod", "legal", "publish") + command)
        }

        then()
        fixtures.zip(commands).forEach { (outcome, command) ->
            val (fixture, exitCode) = outcome
            assertTrue(exitCode != 0) { "$command" }
            assertTrue(fixture.prod.requests.isEmpty() && fixture.console.questions.isEmpty())
        }
    }
}
