package com.bookk.cli.system

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object UtcTime {
    private val TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'UTC'", Locale.ENGLISH)

    fun textOf(time: Instant): String {
        return TIME.format(time.atOffset(ZoneOffset.UTC))
    }
}
