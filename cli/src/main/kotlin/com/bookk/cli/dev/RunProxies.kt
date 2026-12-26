package com.bookk.cli.dev

import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder

internal class RunProxies(
    private val machine: DevMachine,
    private val gost: Gost,
    private val operatorFolder: OperatorFolder,
    private val console: Console,
) {

    operator fun invoke(givenPhone: String?): Int {
        val phone = PhoneAddress.require(givenPhone ?: operatorFolder.requirePhone())
        gost.requireInstalled()
        val addresses = machine.requireAddresses()
        machine.requireFree(DevPort.PROXIES)

        operatorFolder.savePhone(phone)
        console.show(settingsOf(phone, addresses))
        return gost.run(admitted = THIS_MACHINE + addresses + phone)
    }

    private fun settingsOf(phone: String, addresses: List<String>): String {
        return """

            |  Only the phone at $phone and this machine can connect.
            |
            |  Mobile apps                  SOCKS5   ${addressesOf(DevPort.SOCKS5, addresses)}
            |  Telegram Mini App, web app   HTTP     ${addressesOf(DevPort.HTTP, addresses)}
            |
            |  Ctrl+C stops both proxies. 'bookkme dev status' in another terminal tests the whole path.
            |
        """.trimMargin()
    }

    private fun addressesOf(port: DevPort, addresses: List<String>): String {
        return addresses.joinToString(" or ") { "$it:${port.number}" }
    }

    private companion object {
        val THIS_MACHINE = listOf("127.0.0.1", "::1")
    }
}
