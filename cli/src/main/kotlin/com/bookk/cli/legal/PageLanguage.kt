package com.bookk.cli.legal

internal enum class PageLanguage(val title: String, val path: String) {
    ENGLISH(title = "English", path = ""),
    UKRAINIAN(title = "Ukrainian", path = "/uk"),
    POLISH(title = "Polish", path = "/pl"),
}
