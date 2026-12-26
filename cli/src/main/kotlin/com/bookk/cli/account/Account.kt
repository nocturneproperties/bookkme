package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.uuid.Uuid

internal class Account(
    val id: Uuid,
    private val state: String,
    deletesAt: Instant?,
    val isOnHold: Boolean,
    val recoveryUntil: Instant?,
    val businesses: Int,
) {
    val isDemo: Boolean = state == "demo"
    val isErasureRequested: Boolean = state == "erasure requested"
    val isDeletionRequested: Boolean = state == "deletion requested"
    val isCancellationRequested: Boolean = state == "cancellation requested"
    val deletionTime: String? = deletesAt?.let(::textOf)
    val isDeletionPending: Boolean = isDeletionRequested || (deletesAt != null && !isCancellationRequested)

    fun describe(): String {
        return "\n  Found      ${describeFindings()}\n  Account    $id"
    }

    fun describeErased(): String {
        return when (businesses) {
            0 -> "the account"

            1 -> "the account and the business it owns, with its employees, clients and appointments,"

            else ->
                "the account and the $businesses businesses it owns, with their employees, " +
                    "clients and appointments,"
        }
    }

    fun requireErasable(environment: Environment) {
        if (isOnHold) {
            throw CommandRefused(
                "The account is on hold, so it can't be erased. Nothing was changed. If the reason for the hold " +
                    "has ended, lift it with 'bookkme ${environment.word} account release' first.",
            )
        }
        if (isErasureRequested) {
            throw CommandRefused("The account's erasure is already requested. Nothing was changed.")
        }
    }

    private fun describeFindings(): String {
        val hold = if (isOnHold) "on hold" else "no hold"
        val recovery = recoveryUntil?.let { "recovery open until ${textOf(it)}" } ?: "recovery closed"
        return listOf("1 account", describeState(), hold, recovery, describeBusinesses()).joinToString(" · ")
    }

    private fun describeState(): String {
        val deletion = deletionTime?.let { "$DELETION_SCHEDULED for $it" }
        return listOfNotNull(state.takeUnless { it == DELETION_SCHEDULED }, deletion).joinToString(" · ")
    }

    private fun describeBusinesses(): String {
        return when (businesses) {
            0 -> "owns no business"
            1 -> "owns 1 business"
            else -> "owns $businesses businesses"
        }
    }

    companion object {
        private const val DELETION_SCHEDULED = "deletion scheduled"
        private val TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'UTC'", Locale.ENGLISH)

        fun of(answer: Map<String, String>): Account {
            return Account(
                id = Uuid.parseHex(answer["account"] ?: throw CommandRefused("The server's answer has no account.")),
                state = answer["state"].orEmpty(),
                deletesAt = answer["deletes_at"]?.toInstant(),
                isOnHold = answer["hold"] == "1",
                recoveryUntil = answer["recovery_until"]?.toInstant(),
                businesses = answer["businesses"]?.toIntOrNull()
                    ?: throw CommandRefused("The server's answer has no number of businesses."),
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
