package com.bookk.cli.legal

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.Download
import com.bookk.cli.system.Programs

internal class LegalPages(private val programs: Programs) {

    fun requireLive(version: LegalVersion) {
        val missing = PageLanguage.entries.filterNot { isLive(version.addressIn(it)) }
        if (missing.isEmpty()) return

        val languages = missing.joinToString(", ") { it.title }
        val addresses = missing.joinToString("\n") { "  ${version.addressIn(it)}" }
        throw CommandRefused(
            "The page of this version isn't live in $languages. Nothing was changed. " +
                "Deploy the site that has it first, then look at:\n\n$addresses",
        )
    }

    private fun isLive(address: String): Boolean {
        val page = Download.read(address, programs)
            ?: throw CommandRefused("Can't reach $address to check that it is live. Nothing was changed.")
        return page.isFound && namesItself(page.text, address)
    }

    private fun namesItself(html: String, address: String): Boolean {
        return LINK.findAll(html).any { "rel=\"canonical\"" in it.value && "href=\"$address\"" in it.value }
    }

    private companion object {
        val LINK = Regex("<link [^>]*>")
    }
}
