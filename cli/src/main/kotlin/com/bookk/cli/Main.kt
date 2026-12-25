package com.bookk.cli

import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.versionOption
import java.util.Properties

fun main(args: Array<String>) {
    Bookkme()
        .subcommands(GraalvmTest())
        .main(args)
}

private class Bookkme : CoreCliktCommand(name = "bookkme") {
    init {
        versionOption(installedVersion())
    }

    override fun run() = Unit

    private fun installedVersion(): String {
        val properties = Properties()
        javaClass.getResourceAsStream("/version.properties").use(properties::load)
        return properties.getProperty("version")
    }
}

private class GraalvmTest : CoreCliktCommand(name = "graalvm-test") {
    override fun run() {
        val console = requireNotNull(System.console()) { "Run this in a terminal" }
        val name = console.readLine("Name: ")
        val secret = console.readPassword("Email (hidden): ")
        echo("Read $name and ${secret.size} hidden characters")

        val exitCode = EmbeddedDeployment().unpacked { folder ->
            ProcessBuilder("ansible-playbook", "-i", "localhost,", "playbooks/graalvm-test.yml", "--check", "--diff")
                .directory(folder.toFile())
                .inheritIO()
                .start()
                .waitFor()
        }
        if (exitCode != 0) throw ProgramResult(exitCode)
    }
}
