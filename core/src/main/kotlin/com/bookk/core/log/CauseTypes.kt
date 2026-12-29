package com.bookk.core.log

fun Throwable.causeTypes(): String {
    return generateSequence(this) { it.cause }
        .take(MAX_LOGGED_CAUSES)
        .joinToString(", caused by ") { it.javaClass.name }
}

private const val MAX_LOGGED_CAUSES = 10
