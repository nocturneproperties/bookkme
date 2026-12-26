package com.bookk.cli.flag

import com.bookk.cli.CommandRefused

internal data class FeatureFlag(
    val name: String,
    val isOn: Boolean,
    val isVisibleToApps: Boolean,
    val service: String,
) {
    val state: String get() = wordFor(isOn)
    val description: String get() = "$state · $audience · $service"
    private val audience: String get() = if (isVisibleToApps) "visible to the apps" else "server only"

    companion object {
        fun wordFor(isOn: Boolean): String {
            return if (isOn) "on" else "off"
        }

        fun of(text: String): FeatureFlag {
            val parts = text.split(":")
            if (parts.size != 4) refuse()
            val (name, state, audience, service) = parts
            return FeatureFlag(
                name = name,
                isOn = choose(state, yes = "on", no = "off"),
                isVisibleToApps = choose(audience, yes = "apps", no = "server"),
                service = service,
            )
        }

        private fun choose(word: String, yes: String, no: String): Boolean {
            return when (word) {
                yes -> true
                no -> false
                else -> refuse()
            }
        }

        private fun refuse(): Nothing {
            throw CommandRefused("The server's list of flags can't be read.")
        }
    }
}
