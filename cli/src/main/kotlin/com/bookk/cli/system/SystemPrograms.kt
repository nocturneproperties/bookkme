package com.bookk.cli.system

import sun.misc.Signal
import java.io.IOException
import java.lang.ProcessBuilder.Redirect

internal class SystemPrograms : Programs {

    override fun read(command: List<String>, place: Place?): String? {
        val builder = ProcessBuilder(command).startingIn(place)
            .redirectError(if (place == null) Redirect.DISCARD else Redirect.INHERIT)
        return leavingInterruptsToTheProgram { readOutput(builder) }
    }

    override fun readQuietly(command: List<String>, place: Place): String? {
        val builder = ProcessBuilder(command).startingIn(place).redirectError(Redirect.DISCARD)
        return leavingInterruptsToTheProgram { readOutput(builder) }
    }

    override fun send(command: List<String>, input: String, place: Place): String? {
        val builder = ProcessBuilder(command).startingIn(place).redirectError(Redirect.INHERIT)
        return leavingInterruptsToTheProgram { readOutput(builder) { it.write(input) } }
    }

    override fun run(command: List<String>, place: Place): Int {
        val builder = ProcessBuilder(command).startingIn(place).inheritIO()
        return leavingInterruptsToTheProgram { builder.start().waitFor() }
    }

    override fun pipe(commands: List<List<String>>, place: Place): Boolean {
        val builders = commands.map { ProcessBuilder(it).startingIn(place).redirectError(Redirect.INHERIT) }
        builders.first().redirectInput(Redirect.INHERIT)
        builders.last().redirectOutput(Redirect.INHERIT)
        return leavingInterruptsToTheProgram {
            ProcessBuilder.startPipeline(builders)
                .map(Process::waitFor)
                .all { it == 0 }
        }
    }

    private fun ProcessBuilder.startingIn(place: Place?): ProcessBuilder {
        if (place == null) return this
        environment().clear()
        environment().putAll(place.environment)
        return directory(place.folder.toFile())
    }

    private fun <T> leavingInterruptsToTheProgram(run: () -> T): T {
        val interrupt = Signal("INT")
        val previous = Signal.handle(interrupt) { }
        try {
            return run()
        } finally {
            Signal.handle(interrupt, previous)
        }
    }

    private fun readOutput(builder: ProcessBuilder, writeInput: ((Process) -> Unit)? = null): String? {
        val process = try {
            builder.start()
        } catch (_: IOException) {
            return null
        }
        writeInput?.invoke(process)
        val output = process.inputStream.bufferedReader().readText()
        return output.takeIf { process.waitFor() == 0 }
    }

    private fun Process.write(input: String) {
        try {
            outputStream.use { it.write(input.toByteArray()) }
        } catch (_: IOException) {
            return
        }
    }
}
