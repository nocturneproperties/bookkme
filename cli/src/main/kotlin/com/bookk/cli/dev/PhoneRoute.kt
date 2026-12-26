package com.bookk.cli.dev

import com.bookk.cli.system.Download
import com.bookk.cli.system.Programs

internal class PhoneRoute(private val machine: DevMachine, private val programs: Programs) {

    fun check(): List<RoutePart> {
        val api = api()
        val vpn = vpn()
        val socks5Proxy = server(DevPort.SOCKS5)
        val httpProxy = server(DevPort.HTTP)
        val webApp = server(DevPort.WEB_APP)

        val apps = address(APPS, DevPort.SOCKS5, proxy = "socks5h", needs = listOf(api, vpn, socks5Proxy))
        val web = address(WEB_APP, DevPort.HTTP, proxy = "http", needs = listOf(vpn, httpProxy, webApp))
        return listOf(api, vpn, socks5Proxy, httpProxy, webApp, apps, web)
    }

    private fun api(): RoutePart {
        val answer = Download.read("http://localhost$API_PATH", programs, WITHOUT_PROXY)
        val details = if (answer.isFound()) "answers on http://localhost/api/" else "${problemOf(answer)} on port 80"
        return RoutePart("API", answer.isFound(), details)
    }

    private fun vpn(): RoutePart {
        val address = machine.vpnAddress()
        val details = address?.let { "connected as $it" } ?: "not connected"
        return RoutePart("VPN", works = address != null, details)
    }

    private fun server(port: DevPort): RoutePart {
        val works = machine.isListening(port)
        val running = "running on port ${port.number}"
        return RoutePart(port.title, works, details = if (works) running else "not $running, ${port.start}")
    }

    private fun address(url: String, port: DevPort, proxy: String, needs: List<RoutePart>): RoutePart {
        val name = url.removePrefix("https://").substringBefore("/")
        val missing = needs.find { !it.works }?.name
        if (missing != null) return RoutePart(name, works = false, "not tested without the $missing", title = name)

        val answer = Download.read(url, programs, listOf("--proxy", "$proxy://127.0.0.1:${port.number}") + PROXY_ONLY)
        val result = if (answer.isFound()) "answers" else problemOf(answer)
        return RoutePart(name, answer.isFound(), "$result through the ${port.title}", title = name)
    }

    private fun Download?.isFound(): Boolean {
        return this?.isFound == true
    }

    private fun problemOf(answer: Download?): String {
        return if (answer == null) "no answer" else "HTTP ${answer.status}"
    }

    private companion object {
        const val API_PATH = "/api/user/legal"
        const val APPS = "https://local.bookkme.app$API_PATH"
        const val WEB_APP = "https://local-app.bookkme.app/"
        val SHORT = listOf("--max-time", "10")
        val PROXY_ONLY = SHORT + listOf("--noproxy", "")
        val WITHOUT_PROXY = SHORT + listOf("--noproxy", "*", "--proto", "=http")
    }
}
