package com.bookk.cli.legal

import com.bookk.cli.CommandRefused

internal class LegalVersionState(
    private val inEffect: String?,
    private val isPublished: Boolean,
    private val isSuperseded: Boolean,
    val appliesAtOnce: Boolean,
) {

    fun describe(version: LegalVersion): String {
        val current = inEffect?.let { "$it in effect" } ?: "no version in effect"
        val requested = if (isPublished) "already published" else "not published"
        return "\n  Found      ${version.document.title} · $current · ${version.name} $requested"
    }

    fun requirePublishable() {
        if (isPublished) {
            throw CommandRefused(
                "This version is already published, and a published version never changes. Nothing was changed. " +
                    "To correct it, publish a new version.",
            )
        }
        if (isSuperseded) {
            throw CommandRefused(
                "Another version took effect later or takes effect at the same time, so this one would never " +
                    "apply. Nothing was changed.",
            )
        }
    }

    companion object {
        fun of(answer: Map<String, String>): LegalVersionState {
            return LegalVersionState(
                inEffect = answer["in_effect"],
                isPublished = answer.flag("published"),
                isSuperseded = answer.flag("superseded"),
                appliesAtOnce = answer.flag("at_once"),
            )
        }

        private fun Map<String, String>.flag(name: String): Boolean {
            return when (get(name)) {
                "0" -> false
                "1" -> true
                else -> throw CommandRefused("The server's answer says nothing about this version.")
            }
        }
    }
}
