package com.bookk.cli.dev

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.LocalNetwork
import com.bookk.cli.system.NetworkAddress

internal class DevMachine(private val network: LocalNetwork) {

    fun addresses(): List<String> {
        return network.addresses().filterNot(NetworkAddress::isTunnel).map(NetworkAddress::text)
    }

    fun requireAddresses(): List<String> {
        return addresses().ifEmpty { throw CommandRefused("$NO_NETWORK, so no phone can reach it.") }
    }

    fun vpnAddress(): String? {
        return network.addresses().map(NetworkAddress::text).find { it.startsWith("$VPN_NETWORK.") }
    }

    fun isListening(port: DevPort): Boolean {
        return network.isListening(port.number)
    }

    fun requireFree(ports: List<DevPort>) {
        val taken = ports.filter(::isListening).map(DevPort::number)
        if (taken.isEmpty()) return

        val numbers = taken.joinToString(" and ")
        val subject = if (taken.size == 1) "Port $numbers is" else "Ports $numbers are"
        throw CommandRefused(
            "$subject already in use, so no proxy was started. " +
                "'lsof -i :${taken.first()}' shows the program that uses it.",
        )
    }

    companion object {
        const val NO_NETWORK = "This machine isn't on a network"
        const val VPN_NETWORK = "172.16.91"
    }
}
