package com.bookk.cli.dev

internal data class RoutePart(
    val name: String,
    val works: Boolean,
    val details: String,
    val title: String = name.replaceFirstChar(Char::uppercase),
)
