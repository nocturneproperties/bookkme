package com.bookk.cli.command.backup

import com.bookk.cli.backup.RehearseCheckout
import com.bookk.cli.backup.RehearseVersion
import com.bookk.cli.command.base.ProgramCommand
import com.bookk.cli.command.base.Version
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.check
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.arguments.optional
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import kotlin.io.path.Path

internal class BackupRehearseCommand(
    private val rehearseVersion: RehearseVersion,
    private val rehearseCheckout: RehearseCheckout,
) : ProgramCommand(
    name = "rehearse",
    summary = "Run a server version's migrations on the fetched backups, on this machine",
) {
    private val version by argument()
        .help("The published server version whose migrations to run, such as 0.25.0")
        .optional()
        .check("must be ${Version.EXPECTED}", Version::isValid)
    private val checkout by option("--checkout")
        .help("Run the migrations of this checkout instead, before they are released")
    private val until by untilOption()

    override fun runProgram(): Int {
        val chosenVersion = version
        val chosenCheckout = checkout
        return when {
            chosenVersion != null && chosenCheckout == null -> rehearseVersion(chosenVersion, until)
            chosenVersion == null && chosenCheckout != null -> rehearseCheckout(Path(chosenCheckout), until)
            else -> throw UsageError("Give either a server version or --checkout <folder>")
        }
    }
}
