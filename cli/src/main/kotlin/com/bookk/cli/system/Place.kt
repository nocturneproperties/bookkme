package com.bookk.cli.system

import java.nio.file.Path

internal data class Place(
    val folder: Path,
    val environment: Map<String, String>,
)
