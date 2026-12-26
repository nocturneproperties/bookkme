package com.bookk.cli.command.dev

import com.bookk.cli.command.base.ProgramCommand
import com.bookk.cli.dev.RollOutStack
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option

internal class DevRolloutCommand(private val rollOutStack: RollOutStack) : ProgramCommand(
    name = "rollout",
    summary = "Build the server from the checkout you are in and start it",
) {
    private val microservices by option("--microservices").flag()
        .help("Start the five services and Kafka instead of the monolith")

    override fun runProgram(): Int {
        return rollOutStack(asMicroservices = microservices)
    }
}
