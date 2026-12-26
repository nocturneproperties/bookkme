package com.bookk.cli.server

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.createDirectories
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory

internal class ServerReleasesTest {

    private class SutFixture(installed: String = "0.2.0") {
        val programs = mockk<Programs>()
        val place = Place(Files.createTempDirectory("release").resolve("ansible").createDirectories(), emptyMap())
        val sut = ServerReleases(CliBuild(version = installed, isRelease = true), programs)

        fun gitHubAnswers(answer: String?) {
            every { programs.read(any(), any()) } returns answer
        }
    }

    @Test
    fun `should accept a server version that needs this or an older bookkme`() = runUnitTest {
        given()
        val fixtures = listOf("0.2.0", "0.1.9").map { minimum ->
            SutFixture().apply { gitHubAnswers("kotlin.code.style=official\ncli.minimumVersion=$minimum\n\n200") }
        }

        whenn()
        val results = fixtures.map { runCatching { it.sut.requireSupported("0.25.0") } }

        then()
        assertTrue(results.all { it.isSuccess })
        verify(exactly = 1) {
            fixtures.first().programs.read(
                match { "refs/tags/monolith/0.25.0/gradle.properties" in it.last() },
                any(),
            )
        }
    }

    @Test
    fun `should refuse a server version that needs a newer bookkme and say which to install`() = runUnitTest {
        given()
        val fixture = SutFixture(installed = "0.9.0")
        fixture.gitHubAnswers("cli.minimumVersion=0.10.0\n200")

        whenn()
        val result = runCatching { fixture.sut.requireSupported("0.30.0") }

        then()
        val message = requireNotNull(result.exceptionOrNull()?.message)
        assertTrue(result.exceptionOrNull() is CommandRefused)
        assertTrue("needs bookkme 0.10.0" in message)
        assertTrue("bash -s -- 0.10.0" in message)
    }

    @Test
    fun `should accept a server version released before bookkme`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.gitHubAnswers("kotlin.code.style=official\n200")

        whenn()
        val result = runCatching { fixture.sut.requireSupported("0.24.0") }

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should refuse when the version doesn't exist or can't be checked`() = runUnitTest {
        given()
        val expected = mapOf(
            "404: Not Found\n404" to "There is no server version 9.9.9",
            "\n503" to "answered 503",
            null to "Can't reach GitHub",
            "cli.minimumVersion=soon\n200" to "soon",
        )

        whenn()
        val messages = expected.keys.map { answer ->
            val fixture = SutFixture()
            fixture.gitHubAnswers(answer)
            runCatching { fixture.sut.requireSupported("9.9.9") }.exceptionOrNull()
        }

        then()
        expected.values.zip(messages).forEach { (part, error) ->
            assertTrue(error is CommandRefused)
            assertTrue(part in error?.message.orEmpty()) { "$part is missing in ${error?.message}" }
        }
    }

    @Test
    fun `should unpack the files of a server version next to the playbooks`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.gitHubAnswers("\n200")
        every { fixture.programs.run(any(), any()) } returns 0

        whenn()
        val folder = fixture.sut.unpack("0.25.0", fixture.place)

        then()
        assertTrue(folder.isDirectory())
        assertEquals(fixture.place.folder.parent, folder.parent)
        verify(exactly = 1) {
            fixture.programs.read(match { it.last().endsWith("/refs/tags/monolith/0.25.0") }, fixture.place)
        }
        verify(exactly = 1) {
            fixture.programs.run(match { it.first() == "tar" && "$folder" in it }, fixture.place)
        }
    }

    @Test
    fun `should not unpack a version that doesn't exist or arrived damaged`() = runUnitTest {
        given()
        val missing = SutFixture()
        missing.gitHubAnswers("\n404")
        val damaged = SutFixture()
        damaged.gitHubAnswers("\n200")
        every { damaged.programs.run(any(), any()) } returns 1

        whenn()
        val results = listOf(missing, damaged).map { runCatching { it.sut.unpack("9.9.9", it.place) } }

        then()
        assertTrue(results.all { it.exceptionOrNull() is CommandRefused })
        verify(exactly = 0) { missing.programs.run(any(), any()) }
    }

    @Test
    fun `should never need a bookkme newer than the one in this repository`() = runUnitTest {
        given()
        val properties = Properties()
        Path.of("../gradle.properties").inputStream().use(properties::load)

        whenn()
        val minimum = properties.getProperty("cli.minimumVersion")

        then()
        assertFalse(CliBuild.installed().isOlderThan(minimum))
    }
}
