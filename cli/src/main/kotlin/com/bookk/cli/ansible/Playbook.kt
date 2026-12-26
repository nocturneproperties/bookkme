package com.bookk.cli.ansible

internal data class Playbook(
    val file: String,
    val tags: String? = null,
    val variables: Map<String, String> = emptyMap(),
)
