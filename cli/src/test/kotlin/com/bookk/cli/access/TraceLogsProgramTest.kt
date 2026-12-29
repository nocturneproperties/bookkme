package com.bookk.cli.access

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal class TraceLogsProgramTest {

    private class SutFixture {
        private val folder: Path = Files.createTempDirectory("logs")
        private val programs = folder.resolve("programs").createDirectories()
        private val calls = folder.resolve("calls")

        val dockerCalls: String get() = if (calls.exists()) calls.readText() else ""

        fun askProgram(input: String, answer: String?): Outcome {
            val answerFile = folder.resolve("answer").apply { writeText(answer.orEmpty()) }
            val program = listOf(
                "python3", "-I", "$ROLE/bookkme-operations.py", "--operator", "anna", "--level", "operations",
                "--logs", if (answer == null) "false" else "cat '$answerFile'",
            )
            return run(program, input, mapOf("SSH_ORIGINAL_COMMAND" to "trace-logs"))
        }

        fun runScript(input: String, runningContainers: String = "abc\\ndef\\n"): Outcome {
            program(
                "docker",
                "echo \"$*\" >> '$calls'\n[ \"$1\" = ps ] && printf '$runningContainers' || echo answer\n",
            )
            program("timeout", "shift 2\nexec \"$@\"\n")
            return run(
                listOf("/bin/sh", "$ROLE/bookkme-logs.sh"),
                input,
                mapOf("PATH" to "$programs:/usr/bin:/bin"),
            )
        }

        private fun program(name: String, body: String) {
            val file = programs.resolve(name)
            file.writeText("#!/bin/sh\n$body")
            file.toFile().setExecutable(true)
        }

        private fun run(command: List<String>, input: String, environment: Map<String, String>): Outcome {
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .apply { environment().putAll(environment) }
                .start()
            process.outputStream.use { it.write(input.toByteArray()) }
            val output = process.inputStream.bufferedReader().readText()
            return Outcome(process.waitFor(), output)
        }
    }

    private class Outcome(val exitCode: Int, val output: String)

    @Test
    fun `should number the lines of every stream by their time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val answer = """
            {"status": "success", "data": {"resultType": "streams", "result": [
              {"stream": {"level": "error"}, "values": [["1797602700000000002", "failed\n\tat a.b\u001b[31m"]]},
              {"stream": {"level": "info"}, "values": [
                ["1797602700000000001", "sent"], ["1797602700000000010", "a=b"]
              ]}
            ]}}
        """

        whenn()
        val outcome = fixture.askProgram("trace=$TRACE\n", answer)

        then()
        assertEquals(0, outcome.exitCode) { outcome.output }
        assertEquals("1=sent\n2=failed\n3=\tat a.b[31m\n4=a=b\ncomplete=yes\n", outcome.output)
    }

    @Test
    fun `should say when the logs were cut at the limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val values = List(5000) { """["$it", "line"]""" }.joinToString(",")

        whenn()
        val outcome = fixture.askProgram("trace=$TRACE\n", """{"data": {"result": [{"values": [$values]}]}}""")

        then()
        assertTrue(outcome.output.endsWith("5000=line\ncomplete=no\n")) { outcome.output.takeLast(100) }
    }

    @Test
    fun `should refuse another id, failing logs and an answer it can't read`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val outcomes = listOf(
            fixture.askProgram("trace=${TRACE.uppercase()}\n", "{}"),
            fixture.askProgram("trace=$TRACE\nmore=1\n", "{}"),
            fixture.askProgram("trace=$TRACE\n", answer = null),
            fixture.askProgram("trace=$TRACE\n", "{}"),
            fixture.askProgram("trace=$TRACE\n", "nothing"),
        )

        then()
        assertTrue(outcomes.all { it.exitCode == 0 && it.output.startsWith("refused=") }) {
            outcomes.joinToString("\n") { it.output }
        }
    }

    @Test
    fun `should ask Loki only for the lines of the given trace through one container`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val outcome = fixture.runScript("$TRACE\n")

        then()
        assertEquals("answer\n", outcome.output)
        val query = fixture.dockerCalls.lines()[1]
        assertTrue(query.startsWith("exec abc wget -qO- http://loki:3100/loki/api/v1/query_range?query=")) { query }
        assertTrue("%5Btrace%3D$TRACE%20%22&since=336h&limit=5000&direction=forward" in query) { query }
    }

    @Test
    fun `should reach no container for anything but a trace id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val inputs = listOf("", "\n", "$TRACE&query=x\n", "x$TRACE\n", "../admin\n$TRACE\n")

        whenn()
        val outcomes = inputs.map { fixture.runScript(it) }

        then()
        assertTrue(outcomes.all { it.exitCode == 1 && "isn't the id of a trace" in it.output })
        assertEquals("", fixture.dockerCalls)
    }

    @Test
    fun `should say when the monitoring isn't running on the server`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val outcome = fixture.runScript("$TRACE\n", runningContainers = "")

        then()
        assertEquals(1, outcome.exitCode)
        assertTrue("isn't running" in outcome.output) { outcome.output }
    }

    private companion object {
        const val ROLE = "deployment/ansible/roles/ssh_access/files"
        const val TRACE = "0123456789abcdef0123456789abcdef"
    }
}
