package com.bookk.cli.dev

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.io.path.writeText

internal class RolloutScriptsTest {

    private class SutFixture(private val script: String, private val failingStep: String = "no such step") {
        private val checkout: Path = Files.createTempDirectory("checkout")
        private val programs = checkout.resolve("programs").createDirectories()
        private val devFolder = checkout.resolve("deployment/dev")
        private val log = checkout.resolve("steps")

        val steps: List<String> get() = if (log.exists()) log.readLines() else emptyList()

        init {
            devFolder.resolve("service").createDirectories()
            ROLLOUT_FILES.forEach { Path.of("../deployment/dev", it).copyTo(devFolder.resolve(it)) }
            program(programs.resolve("docker"))
            program(checkout.resolve("gradlew"))
        }

        fun run(): Int {
            val builder = ProcessBuilder("/bin/sh", script).directory(devFolder.toFile()).redirectErrorStream(true)
            builder.environment().clear()
            builder.environment().putAll(
                mapOf(
                    "PATH" to "$programs:/usr/bin:/bin",
                    "DOCKER_CONTEXT" to "swarm-manager",
                    "DOCKER_HOST" to "ssh://root@203.0.113.10",
                    "LOG" to "$log",
                    "FAILING_STEP" to failingStep,
                ),
            )
            val process = builder.start()
            process.inputStream.bufferedReader().readText()
            return process.waitFor()
        }

        private fun program(file: Path) {
            file.writeText(FAKE_PROGRAM)
            file.toFile().setExecutable(true)
        }

        private companion object {
            val SERVICES = listOf("monolith", "auth", "user", "business", "appointments", "notifications", "billing")
            val ROLLOUT_FILES = SCRIPTS + SERVICES.map { "service/$it.env" }
            val FAKE_PROGRAM = """
                #!/bin/sh
                step="${'$'}(basename "${'$'}0") ${'$'}*"
                echo "context=${'$'}DOCKER_CONTEXT host=${'$'}DOCKER_HOST ${'$'}step" >> "${'$'}LOG"
                case "${'$'}step" in *"${'$'}FAILING_STEP"*) exit 1 ;; esac
                case "${'$'}step" in "docker version"*) echo arm64 ;; esac
            """.trimIndent()
        }
    }

    @Test
    fun `should use the Docker on this machine without switching the selected context`() = runUnitTest {
        given()
        val fixtures = SCRIPTS.map { SutFixture(it) }

        whenn()
        val exitCodes = fixtures.map { it.run() }

        then()
        assertEquals(listOf(0, 0), exitCodes)
        fixtures.forEach { fixture ->
            assertTrue(
                fixture.steps.all {
                    it.startsWith("context=default host= ")
                },
            ) { fixture.steps.joinToString("\n") }
            assertFalse(fixture.steps.any { "context use" in it })
            assertTrue(fixture.steps.any { "publishImageToLocalRegistry" in it && "platforms=linux/arm64" in it })
        }
    }

    @Test
    fun `should start the application only after the database and nginx are up`() = runUnitTest {
        given()
        val fixtures = SCRIPTS.map { SutFixture(it) }

        whenn()
        fixtures.forEach { it.run() }

        then()
        fixtures.zip(APPLICATION_FILES).forEach { (fixture, applicationFile) ->
            val environment = fixture.steps.indexOfFirst { "up -d --wait database redis nginx" in it }
            val application = fixture.steps.indexOfFirst { "$applicationFile up -d" in it }
            assertTrue(environment in 0..<application)
        }
    }

    @Test
    fun `should stop at the first step that fails`() = runUnitTest {
        given()
        val failures =
            listOf(
                "docker version",
                "environment-compose.yml up -d",
                "up -d --wait",
                "publishImageToLocalRegistry",
                "s-compose.yml up -d",
                "container prune",
            )

        whenn()
        val runs = SCRIPTS.flatMap { script ->
            failures.map { step ->
                val failing = if (script == "rollout.sh") step else step.replace("s-compose", "monolith-compose")
                val fixture = SutFixture(script, failing)
                Triple(failing, fixture, fixture.run())
            }
        }

        then()
        runs.forEach { (failing, fixture, exitCode) ->
            assertNotEquals(0, exitCode) { failing }
            assertTrue(failing in fixture.steps.last()) { "$failing\n${fixture.steps.joinToString("\n")}" }
        }
    }

    @Test
    fun `should clean up only the containers and images of the dev stack`() = runUnitTest {
        given()
        val fixtures = SCRIPTS.map { SutFixture(it) }

        whenn()
        fixtures.forEach { it.run() }

        then()
        fixtures.forEach { fixture ->
            val builds = fixture.steps.filter { "publishImageToLocalRegistry" in it }
            assertTrue(builds.all { "-Djib.container.labels=com.bookkme.dev=true" in it })
            assertEquals(
                listOf(
                    "docker container prune --force --filter label=com.docker.compose.project=dev " +
                        "--filter label=com.docker.compose.project.working_dir=",
                    "docker image prune --force --filter label=com.bookkme.dev=true",
                ),
                fixture.steps.filter { "prune" in it }
                    .map { it.substringAfter("host= ") }
                    .map { it.replace(Regex("working_dir=/.*/deployment/dev$"), "working_dir=") },
            )
        }
    }

    private companion object {
        val SCRIPTS = listOf("rollout-monolith.sh", "rollout.sh")
        val APPLICATION_FILES = listOf("monolith-compose.yml", "microservices-compose.yml")
    }
}
