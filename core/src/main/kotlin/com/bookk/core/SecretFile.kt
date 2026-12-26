package com.bookk.core

import java.io.File

fun readSecret(variable: String, environment: (String) -> String? = System::getenv): String? {
    return environment(variable) ?: readSecretFile(variable, environment)
}

fun readSecretFile(variable: String, environment: (String) -> String? = System::getenv): String? {
    return File(secretFilePath(variable, environment))
        .takeIf { it.exists() }
        ?.readText()
        ?.trim()
}

internal fun secretFilePath(variable: String, environment: (String) -> String?): String {
    val secretName = variable.removePrefix("APPLICATION_").lowercase()
    return environment("${variable}_FILE") ?: "/run/secrets/$secretName"
}
