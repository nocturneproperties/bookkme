package com.bookk.cli.flag

import com.bookk.cli.CommandRefused
import com.bookk.cli.access.OperationsServer

internal class FeatureFlags(private val server: OperationsServer) {

    fun requireReady(changes: Boolean) {
        if (changes) server.requireChangesAllowed()
        server.requireReady()
    }

    fun list(): List<FeatureFlag> {
        return flagsIn(server.send("flag-list"))
    }

    fun set(name: String, isOn: Boolean, request: Int) {
        val fields = mapOf("request" to "$request", "flag" to name, "enabled" to if (isOn) "1" else "0")
        val changed = flagsIn(server.send("flag-set", fields)).find { it.name == name }
        if (changed?.isOn != isOn) {
            throw CommandRefused(
                "The server says that $name is still ${FeatureFlag.wordFor(!isOn)}. Look at it with 'flag list'.",
            )
        }
    }

    private fun flagsIn(answer: Map<String, String>): List<FeatureFlag> {
        return answer["flags"]?.split(",").orEmpty().map(FeatureFlag::of)
    }
}
