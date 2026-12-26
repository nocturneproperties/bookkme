package com.bookk.cli.system

internal class FakeContainer(
    private val id: String,
    private val status: String,
    private val labels: Map<String, String>,
) {

    fun matches(command: List<String>): Boolean {
        return filtersOf(command).all { filter ->
            val (label, value) = filter.removePrefix("label=").split("=")
            labels[label] == value
        }
    }

    fun lineFor(command: List<String>): String {
        if ("--quiet" in command) return id
        return command.last()
            .replace("{{.ID}}", id)
            .replace("{{.Status}}", status)
            .replace(LABEL) { labels[it.groupValues[1]].orEmpty() }
    }

    private fun filtersOf(command: List<String>): List<String> {
        return command.zipWithNext()
            .filter { (option, _) -> option == "--filter" }
            .map { (_, filter) -> filter }
    }

    companion object {
        private val LABEL = Regex("""\{\{\.Label "([^"]+)"}}""")

        fun ofStack(
            id: String,
            service: String,
            status: String,
            folder: String,
            labels: Map<String, String> = emptyMap(),
        ): FakeContainer {
            val composeLabels = mapOf(
                "com.docker.compose.project" to "dev",
                "com.docker.compose.project.working_dir" to folder,
                "com.docker.compose.service" to service,
            )
            return FakeContainer(id, status, composeLabels + labels)
        }

        fun list(containers: List<FakeContainer>, command: List<String>): String {
            return containers.filter { it.matches(command) }.joinToString("\n") { it.lineFor(command) }
        }
    }
}
