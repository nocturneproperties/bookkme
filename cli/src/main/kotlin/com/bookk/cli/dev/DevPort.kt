package com.bookk.cli.dev

internal enum class DevPort(val number: Int, val title: String, val start: String) {
    SOCKS5(number = 8889, title = "SOCKS5 proxy", start = "start it with 'bookkme dev proxy'"),
    HTTP(number = 8082, title = "HTTP proxy", start = "start it with 'bookkme dev proxy'"),
    WEB_APP(number = 8081, title = "web app server", start = "start it in your checkout of bookkme-client"),
    ;

    companion object {
        val PROXIES = listOf(SOCKS5, HTTP)
    }
}
