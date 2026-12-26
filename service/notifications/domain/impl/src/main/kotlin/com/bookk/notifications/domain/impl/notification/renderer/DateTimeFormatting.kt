package com.bookk.notifications.domain.impl.notification.renderer

import com.bookk.core.domain.entity.Language
import com.bookk.core.i18n.toLocale
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDateTime
import kotlinx.datetime.toLocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Instant

private val FORMATTERS: Map<Language, DateTimeFormatter> = mapOf(
    Language.EN to DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Language.EN.toLocale()),
    Language.UK to DateTimeFormatter.ofPattern("d MMMM yyyy 'р.', HH:mm", Language.UK.toLocale()),
    Language.PL to DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Language.PL.toLocale()),
)

private val TIME_FORMATTERS: Map<Language, DateTimeFormatter> = mapOf(
    Language.EN to DateTimeFormatter.ofPattern("h:mm a", Language.EN.toLocale()),
    Language.UK to DateTimeFormatter.ofPattern("HH:mm", Language.UK.toLocale()),
    Language.PL to DateTimeFormatter.ofPattern("HH:mm", Language.PL.toLocale()),
)

private val DATE_FORMATTERS: Map<Language, DateTimeFormatter> = mapOf(
    Language.EN to DateTimeFormatter.ofPattern("MMM d, yyyy", Language.EN.toLocale()),
    Language.UK to DateTimeFormatter.ofPattern("d MMMM yyyy 'року'", Language.UK.toLocale()),
    Language.PL to DateTimeFormatter.ofPattern("d MMMM yyyy", Language.PL.toLocale()),
)

internal fun Instant.formatLocalizedDate(timeZone: TimeZone, language: Language): String {
    val javaDateTime = toLocalDateTime(timeZone).toJavaLocalDateTime()
    return DATE_FORMATTERS.getValue(language).format(javaDateTime)
}

internal fun Instant.formatLocalizedTime(timeZone: TimeZone, language: Language): String {
    val javaDateTime = toLocalDateTime(timeZone).toJavaLocalDateTime()
    return TIME_FORMATTERS.getValue(language).format(javaDateTime)
}

internal fun Instant.formatLocalized(timeZone: TimeZone, language: Language): String {
    val javaDateTime = toLocalDateTime(timeZone).toJavaLocalDateTime()
    return FORMATTERS.getValue(language).format(javaDateTime)
}
