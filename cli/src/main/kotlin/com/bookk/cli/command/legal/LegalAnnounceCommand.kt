package com.bookk.cli.command.legal

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.bookk.cli.legal.AnnounceLegalVersion
import com.bookk.cli.legal.LegalDocument
import com.bookk.cli.legal.LegalVersion
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.check
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.enum

internal class LegalAnnounceCommand(private val announceLegalVersion: AnnounceLegalVersion) : BookkmeCommand(
    name = "announce",
    summary = "Tell people about a published version before it takes effect",
) {
    private val document by argument().enum<LegalDocument> { it.word }
        .help("The document: privacy, terms or dpa")
    private val version by argument()
        .help("The published version, such as 2027-03-01")
        .check("must be ${LegalVersion.EXPECTED_NAME}", LegalVersion::isValidName)
    private val request by requestOption()
    private val check by option("--check").flag()
        .help("Only show whom the notice reaches, or how many accounts are still marked")

    override fun run() {
        announceLegalVersion(document, version, request, onlyCheck = check)
    }
}
