package com.bookk.cli.trace

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.LocalDocker

internal class DevTraceLogs(private val docker: LocalDocker) : TraceLogs {

    override fun read(traceId: String): TraceLog {
        val lines = containers()
            .flatMap(::entriesOf)
            .filter { "[trace=$traceId " in it.lines.first() }
            .sortedBy(Entry::time)
            .flatMap(Entry::lines)
        return TraceLog(lines, isComplete = true)
    }

    private fun containers(): List<String> {
        val ids = docker.listDevContainers(listOf("--all", "--quiet")).orEmpty().lines().filter(String::isNotBlank)
        return ids.ifEmpty {
            throw CommandRefused("The dev stack isn't on this machine. Start it with 'bookkme dev rollout'.")
        }
    }

    private fun entriesOf(container: String): List<Entry> {
        val entries = mutableListOf<Entry>()
        val log = docker.readQuietly(listOf("logs", "--timestamps", container)).orEmpty()
        log.lineSequence().filter(String::isNotEmpty).forEach { line ->
            val time = line.substringBefore(" ")
            val text = line.substringAfter(" ", missingDelimiterValue = "")
            if (ENTRY_START.containsMatchIn(text)) {
                entries += Entry(time, mutableListOf(text))
            } else {
                entries.lastOrNull()?.lines?.add(text)
            }
        }
        return entries
    }

    private class Entry(val time: String, val lines: MutableList<String>)

    private companion object {
        val ENTRY_START = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""")
    }
}
