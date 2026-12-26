package com.bookk.cli.system

import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

internal class LocalNetwork {

    fun addresses(): List<NetworkAddress> {
        return NetworkInterface.networkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isForContainers() }
            .flatMap(::addressesOf)
    }

    fun isListening(port: Int): Boolean {
        return try {
            Socket().use { it.connect(InetSocketAddress(THIS_MACHINE, port), TIMEOUT_MILLISECONDS) }
            true
        } catch (_: IOException) {
            false
        }
    }

    private fun NetworkInterface.isForContainers(): Boolean {
        return CONTAINER_INTERFACES.any(name::startsWith)
    }

    private fun addressesOf(network: NetworkInterface): List<NetworkAddress> {
        return network.inetAddresses.toList()
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .map { NetworkAddress(it.hostAddress, isTunnel = network.isPointToPoint) }
    }

    private companion object {
        const val THIS_MACHINE = "127.0.0.1"
        const val TIMEOUT_MILLISECONDS = 1000
        val CONTAINER_INTERFACES = listOf("docker", "br-", "veth")
    }
}
