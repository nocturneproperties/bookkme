package com.bookk.cli.command.legal

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.Moment
import com.bookk.cli.command.base.requestOption
import com.bookk.cli.legal.LegalDocument
import com.bookk.cli.legal.LegalVersion
import com.bookk.cli.legal.PublishLegalVersion
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.check
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import com.github.ajalt.clikt.parameters.types.enum
import java.time.ZoneOffset

internal class LegalPublishCommand(private val publishLegalVersion: PublishLegalVersion) : BookkmeCommand(
    name = "publish",
    summary = "Publish a version of a legal document whose page is live",
) {
    private val document by argument().enum<LegalDocument> { it.word }
        .help("The document: privacy, terms or dpa")
    private val version by argument()
        .help("The version, as in the address of its page, such as 2027-03-01")
        .check("must be ${LegalVersion.EXPECTED_NAME}", LegalVersion::isValidName)
    private val effective by option("--effective")
        .help("When the version takes effect in UTC, such as '2027-03-01 00:00:00'")
        .convert { Moment.of(it)?.toInstant(ZoneOffset.UTC) ?: fail("$it is not ${Moment.EXPECTED}") }
        .required()
    private val request by requestOption()
    private val check by option("--check").flag().help("Only check the page and show what would change")

    override fun run() {
        publishLegalVersion(LegalVersion(document, version, effective), request, onlyCheck = check)
    }
}
