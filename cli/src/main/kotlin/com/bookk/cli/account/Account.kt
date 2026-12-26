package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.uuid.Uuid

internal class Account(
    val id: Uuid,
    private val state: String,
    private val deletesAt: Instant?,
    private val isOnHold: Boolean,
    val recoveryUntil: Instant?,
) {
    val isDemo: Boolean = state == "demo"

    fun describe(): String {
        return "\n  Found      ${describeFindings()}\n  Account    $id"
    }

    private fun describeFindings(): String {
        val hold = if (isOnHold) "on hold" else "no hold"
        val recovery = recoveryUntil?.let { "recovery open until ${textOf(it)}" } ?: "recovery closed"
        return listOf("1 account", describeState(), hold, recovery).joinToString(" · ")
    }

    private fun describeState(): String {
        return if (deletesAt == null) state else "$state for ${textOf(deletesAt)}"
    }

    companion object {
        private val TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'UTC'", Locale.ENGLISH)

        fun of(answer: Map<String, String>): Account {
            return Account(
                id = Uuid.parseHex(answer["account"] ?: throw CommandRefused("The server's answer has no account.")),
                state = answer["state"].orEmpty(),
                deletesAt = answer["deletes_at"]?.toInstant(),
                isOnHold = answer["hold"] == "1",
                recoveryUntil = answer["recovery_until"]?.toInstant(),
            )
        }

        fun textOf(time: Instant): String {
            return TIME.format(time.atOffset(ZoneOffset.UTC))
        }

        private fun String.toInstant(): Instant {
            return Instant.ofEpochSecond(toLong())
        }
    }
}
