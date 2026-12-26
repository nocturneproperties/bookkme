package com.bookk.cli.system

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.ServerSocket

internal class LocalNetworkTest {

    @Test
    fun `should tell whether a program listens on a port`() = runUnitTest {
        given()
        val sut = LocalNetwork()
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))

        whenn()
        val whileOpen = sut.isListening(server.localPort)
        server.close()
        val afterwards = sut.isListening(server.localPort)

        then()
        assertTrue(whileOpen)
        assertFalse(afterwards)
    }

    @Test
    fun `should leave out the addresses only this machine can reach`() = runUnitTest {
        given()
        val sut = LocalNetwork()

        whenn()
        val addresses = sut.addresses()

        then()
        assertFalse(addresses.any { it.text.startsWith("127.") || ":" in it.text })
    }
}
