package com.bookk.cli.legal

internal enum class PageLanguage(val title: String, val code: String, val path: String) {
    ENGLISH(title = "English", code = "en", path = ""),
    UKRAINIAN(title = "Ukrainian", code = "uk", path = "/uk"),
    POLISH(title = "Polish", code = "pl", path = "/pl"),
}
