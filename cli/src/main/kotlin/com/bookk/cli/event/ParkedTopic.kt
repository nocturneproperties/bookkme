package com.bookk.cli.event

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.UtcTime
import java.time.Instant

internal data class ParkedTopic(
    val service: String,
    val topic: String,
    val parked: Int,
    val requested: Int,
    val since: Instant,
) {
    val waiting: Int get() = parked - requested
    val description: String get() = "$parked parked · since ${UtcTime.textOf(since)}$requestedText"
    private val requestedText: String
        get() {
            return when (requested) {
                0 -> ""
                parked -> " · replay requested"
                else -> " · replay requested for $requested"
            }
        }

    companion object {
        fun of(text: String): ParkedTopic {
            val parts = text.split(":")
            if (parts.size != 5) refuse()
            val (service, topic, parked, requested, since) = parts
            return ParkedTopic(
                service = service,
                topic = topic,
                parked = parked.toIntOrNull() ?: refuse(),
                requested = requested.toIntOrNull() ?: refuse(),
                since = Instant.ofEpochSecond(since.toLongOrNull() ?: refuse()),
            )
        }

        private fun refuse(): Nothing {
            throw CommandRefused("The server's list of parked events can't be read.")
        }
    }
}
