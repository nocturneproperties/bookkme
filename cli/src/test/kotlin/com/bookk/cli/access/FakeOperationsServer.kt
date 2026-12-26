package com.bookk.cli.access

import com.bookk.cli.CommandRefused

internal class FakeOperationsServer(private val allowsChanges: Boolean = true) : OperationsServer {
    private val answers = mutableMapOf<String, Map<String, String>>()
    val requests = mutableListOf<Pair<String, Map<String, String>>>()
    var isReady = true

    fun answers(request: String, vararg values: Pair<String, String>) {
        answers[request] = mapOf(*values)
    }

    override fun requireReady() {
        if (!isReady) throw CommandRefused("update bookkme first")
    }

    override fun requireChangesAllowed() {
        if (!allowsChanges) throw CommandRefused("only works in check mode")
    }

    override fun send(request: String, fields: Map<String, String>): Map<String, String> {
        requests += request to fields
        return answers[request] ?: throw CommandRefused("No account has this email address.")
    }
}
