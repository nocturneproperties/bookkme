package com.bookk.cli.legal

import com.bookk.cli.CommandRefused
import com.bookk.cli.legal.NoticeReach.Companion.accountsText
import com.bookk.cli.system.UtcTime
import java.time.Duration
import java.time.Instant

internal class LegalAnnouncement(
    private val effectiveAt: Instant,
    private val timeLeft: Duration,
    private val announcedAt: Instant?,
    private val marked: Int,
    waiting: Int,
    private val reach: NoticeReach,
) {
    private val sendingTime: Duration = NOTICE_INTERVAL.multipliedBy(runsFor(waiting + reach.accounts))
    val accounts: Int = reach.accounts
    val isAnnounced: Boolean = announcedAt != null
    val isShortNotice: Boolean = timeLeft - sendingTime < NOTICE_PERIOD

    fun describe(title: String): String {
        val announced = announcedAt?.let { "announced ${UtcTime.textOf(it)}" } ?: "not announced"
        return "\n  Found      $title · in effect from ${UtcTime.textOf(effectiveAt)} · $announced"
    }

    fun describeProgress(): String {
        val left = if (marked == 0) "none left, every notice is queued" else "${accountsText(marked)} still marked"
        return "  Sending    $left"
    }

    fun requireAnnounceable() {
        if (isAnnounced) {
            throw CommandRefused("This version is already announced, and nobody is told twice. Nothing was changed.")
        }
        if (!timeLeft.isPositive) {
            throw CommandRefused("This version is already in effect, so it can't be announced. Nothing was changed.")
        }
    }

    fun describePlan(): String {
        val sending = "  Sending    ${describeSendingTime()}, at most $NOTICES_PER_RUN notices every " +
            "${NOTICE_INTERVAL.toMinutes()} minutes"
        val warning =
            "\n  Warning    The last person is told less than ${NOTICE_PERIOD.toDays()} days before it takes " +
                "effect, which only a legal obligation or an immediate danger allows"
        return reach.describe() + "\n" + sending + if (isShortNotice) warning else ""
    }

    private fun describeSendingTime(): String {
        val days = (sendingTime.toMinutes() + MINUTES_PER_DAY - 1) / MINUTES_PER_DAY
        return if (days <= 1) "within a day" else "about $days days"
    }

    companion object {
        private const val NOTICES_PER_RUN = 12
        private const val MINUTES_PER_DAY = 1_440
        private val NOTICE_INTERVAL = Duration.ofMinutes(10)
        private val NOTICE_PERIOD = Duration.ofDays(15)

        fun of(answer: Map<String, String>): LegalAnnouncement {
            val effective = answer["effective"]
                ?: throw CommandRefused("This version isn't published. Nothing was changed. Publish it first.")
            return LegalAnnouncement(
                effectiveAt = Instant.ofEpochSecond(numberIn(effective)),
                timeLeft = Duration.ofSeconds(numberIn(answer["seconds_left"])),
                announcedAt = answer["announced"]?.let { Instant.ofEpochSecond(numberIn(it)) },
                marked = answer.count("marked"),
                waiting = answer.count("waiting"),
                reach = NoticeReach(
                    accounts = answer.count("accounts"),
                    email = answer.count("email"),
                    emailUnsure = answer.count("email_unsure"),
                    push = answer.count("push"),
                    telegram = answer.count("telegram"),
                    unreached = answer.count("unreached"),
                ),
            )
        }

        private fun runsFor(notices: Int): Long {
            return (notices + NOTICES_PER_RUN - 1L) / NOTICES_PER_RUN
        }

        private fun Map<String, String>.count(name: String): Int {
            return numberIn(get(name)).toInt()
        }

        private fun numberIn(text: String?): Long {
            return text?.toLongOrNull()
                ?: throw CommandRefused("The server's answer doesn't say whom this version concerns.")
        }
    }
}
