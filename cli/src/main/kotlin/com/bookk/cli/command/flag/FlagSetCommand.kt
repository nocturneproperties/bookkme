package com.bookk.cli.command.flag

import com.bookk.cli.command.base.BookkmeCommand
import com.bookk.cli.command.base.requestOption
import com.bookk.cli.flag.SetFlag
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.choice

internal class FlagSetCommand(private val setFlag: SetFlag) : BookkmeCommand(
    name = "set",
    summary = "Turn a feature on or off for everyone",
) {
    private val flag by argument().help("The flag, as 'flag list' shows it")
    private val isOn by argument("state").choice("on" to true, "off" to false).help("on or off")
    private val request by requestOption()
    private val check by option("--check").flag().help("Only show what would change")

    override fun run() {
        setFlag(flag, isOn, request, onlyCheck = check)
    }
}
