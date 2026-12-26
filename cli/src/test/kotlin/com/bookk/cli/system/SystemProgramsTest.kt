package com.bookk.cli.system

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.io.path.Path

internal class SystemProgramsTest {

    private class SutFixture {
        val place = Place(Path("/"), mapOf("PATH" to "/usr/bin:/bin"))
        val sut = SystemPrograms()
    }

    @Test
    fun `should hand over the input and return the output`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val output = fixture.sut.send(listOf("cat"), "email=a@b.c\n", fixture.place)

        then()
        assertEquals("email=a@b.c\n", output)
    }

    @Test
    fun `should return nothing when the program fails, also before it read the input`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val output = fixture.sut.send(listOf("false"), "x".repeat(1_000_000), fixture.place)

        then()
        assertNull(output)
    }
}
