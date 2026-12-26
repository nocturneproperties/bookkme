package com.bookk.cli.access

internal interface OperationsServer {
    fun requireReady()

    fun requireChangesAllowed()

    fun send(request: String, fields: Map<String, String> = emptyMap()): Map<String, String>
}
