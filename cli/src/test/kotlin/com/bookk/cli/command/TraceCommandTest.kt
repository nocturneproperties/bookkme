package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.access.FakeOperationsServer
import com.bookk.cli.release.CliBuild
import com.bookk.cli.system.FakeConsole
import com.bookk.cli.system.LocalDocker
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import com.bookk.cli.trace.DevTraceLogs
import com.bookk.cli.trace.ServerTraceLogs
import com.bookk.cli.trace.ShowTrace
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.Path

internal class TraceCommandTest {

    private class SutFixture {
        val console = FakeConsole()
        val prod = FakeOperationsServer(allowsChanges = false)
        private val programs = mockk<Programs>()
        private val sut = BookkmeCli(
            build = CliBuild(version = "1.2.3", isRelease = false),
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
                events = Environment.entries.associateWith { mockEventOperations() },
                traces = mapOf(
                    Environment.PROD to ShowTrace(ServerTraceLogs(prod), console),
                    Environment.DEV to ShowTrace(DevTraceLogs(LocalDocker(programs, PLACE)), console),
                ),
            ),
        )

        fun devLogs(vararg logs: Pair<String, String>) {
            every { programs.read(match { "ps" in it && "--all" in it }, PLACE) } returns
                logs.joinToString("\n") { it.first }
            logs.forEach { (id, log) ->
                val command = listOf("docker", "--context", "default", "logs", "--timestamps", id)
                every { programs.readQuietly(command, PLACE) } returns log
            }
        }

        fun run(command: String): Int {
            return sut.run(command.split(" "))
        }
    }

    @Test
    fun `should show the lines of a trace on production in the order the server gives them`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.prod.answers("trace-logs", "1" to "first a=b", "2" to "second", "complete" to "yes")

        whenn()
        val exitCode = fixture.run("prod trace $TRACE")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        assertEquals(listOf("trace-logs" to mapOf("trace" to TRACE)), fixture.prod.requests)
        assertEquals("first a=b\nsecond", fixture.console.output)
        assertEquals("", fixture.console.errors)
    }

    @Test
    fun `should say when the server has more lines than it gives`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.prod.answers("trace-logs", "1" to "first", "complete" to "no")

        whenn()
        val exitCode = fixture.run("prod trace $TRACE")

        then()
        assertEquals(0, exitCode)
        assertEquals("first", fixture.console.output)
        assertTrue("more lines" in fixture.console.errors)
    }

    @Test
    fun `should say when no line has the trace`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.prod.answers("trace-logs", "complete" to "yes")
        fixture.devLogs("app" to "")

        whenn()
        val exitCodes = listOf("prod", "dev").map { fixture.run("$it trace $TRACE") }

        then()
        assertEquals(listOf(1, 1), exitCodes)
        assertEquals(2, fixture.console.errors.lines().count { "No log line has the trace $TRACE" in it })
    }

    @Test
    fun `should refuse what isn't a trace id before asking the server`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ids = listOf("123", "${TRACE}0", "$TRACE\"}", "g".repeat(32))

        whenn()
        val exitCodes = ids.map { fixture.run("prod trace $it") }

        then()
        assertEquals(List(ids.size) { 1 }, exitCodes)
        assertTrue(fixture.prod.requests.isEmpty())
    }

    @Test
    fun `should not read logs from a server with another program`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.prod.isReady = false

        whenn()
        val exitCode = fixture.run("prod trace $TRACE")

        then()
        assertEquals(1, exitCode)
        assertTrue(fixture.prod.requests.isEmpty())
    }

    @Test
    fun `should merge the lines of every dev container by time and keep a stack trace with its line`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.devLogs(
            "app" to """
                2026-12-29T12:00:01.000000001Z 2026-12-29 12:00:01,000 [trace=$TRACE request:1 -]: sent
                2026-12-29T12:00:02.000000000Z 2026-12-29 12:00:02,000 [trace=$OTHER request:2 -]: other
                2026-12-29T12:00:02.000000001Z other stack trace
                2026-12-29T12:00:04.000000000Z 2026-12-29 12:00:04,000 [trace=$TRACE event:1 request:1]: failed
                2026-12-29T12:00:04.000000001Z java.lang.IllegalStateException: boom
                2026-12-29T12:00:04.000000002Z ${"\t"}at com.bookk.Thing
                2026-12-29T12:00:05.000000000Z 2026-12-29 12:00:05,000 [trace=-]: GET /$TRACE
            """.trimIndent(),
            "other" to "2026-12-29T12:00:03.000000000Z 2026-12-29 12:00:03,000 [trace=$TRACE event:1 -]: handled\n",
        )

        whenn()
        val exitCode = fixture.run("dev trace $TRACE")

        then()
        assertEquals(0, exitCode) { fixture.console.errors }
        val expected = """
            2026-12-29 12:00:01,000 [trace=$TRACE request:1 -]: sent
            2026-12-29 12:00:03,000 [trace=$TRACE event:1 -]: handled
            2026-12-29 12:00:04,000 [trace=$TRACE event:1 request:1]: failed
            java.lang.IllegalStateException: boom
            ${"\t"}at com.bookk.Thing
        """.trimIndent()
        assertEquals(expected, fixture.console.output)
        assertTrue(fixture.prod.requests.isEmpty())
    }

    @Test
    fun `should say when there is no dev stack`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.devLogs()

        whenn()
        val exitCode = fixture.run("dev trace $TRACE")

        then()
        assertEquals(1, exitCode)
        assertTrue("dev rollout" in fixture.console.errors)
    }

    private companion object {
        const val TRACE = "0123456789abcdef0123456789abcdef"
        const val OTHER = "ffffffffffffffffffffffffffffffff"
        val PLACE = Place(Path("/home"), mapOf("PATH" to "/bin"))
    }
}
