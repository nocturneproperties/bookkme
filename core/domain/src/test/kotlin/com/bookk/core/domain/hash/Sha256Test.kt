package com.bookk.core.domain.hash

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class Sha256Test {

    @Test
    fun `should hash bytes to lowercase hex`() = runUnitTest {
        given()
        val bytes = "abc".encodeToByteArray()

        whenn()
        val hash = bytes.sha256Hex()

        then()
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash)
    }

    @Test
    fun `should hash an empty array`() = runUnitTest {
        given()
        val bytes = ByteArray(0)

        whenn()
        val hash = bytes.sha256Hex()

        then()
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", hash)
    }
}
