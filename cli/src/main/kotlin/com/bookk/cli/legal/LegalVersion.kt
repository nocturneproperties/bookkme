package com.bookk.cli.legal

import com.bookk.cli.system.UtcTime
import java.time.Instant

internal data class LegalVersion(val document: LegalDocument, val name: String, val effectiveAt: Instant) {
    val effectiveTime: String = UtcTime.textOf(effectiveAt)

    fun addressIn(language: PageLanguage): String {
        return "$SITE${language.path}/${document.word}/$name"
    }

    fun fields(): Map<String, String> {
        return mapOf("document" to document.name, "version" to name, "effective" to "${effectiveAt.epochSecond}")
    }

    companion object {
        const val EXPECTED_NAME = "at most 32 letters, digits, dots, dashes and underscores, such as 2027-03-01"
        private const val SITE = "https://bookkme.com"
        private val NAME = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,31}""")

        fun isValidName(name: String): Boolean {
            return NAME.matches(name)
        }
    }
}
