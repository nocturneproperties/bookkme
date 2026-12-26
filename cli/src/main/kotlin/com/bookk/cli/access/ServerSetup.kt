package com.bookk.cli.access

internal class ServerSetup(
    val operator: String,
    val level: String,
    val release: String,
    private val program: String,
    private val procedures: String,
) {
    val hasDatabase: Boolean = procedures != NO_PROCEDURES

    fun runs(program: String, procedures: String): Boolean {
        return this.program == program && (!hasDatabase || this.procedures == procedures)
    }

    companion object {
        const val NO_DATABASE = "This server doesn't have the database that account commands need, so it isn't " +
            "remembered. Name the one that has it: 'bookkme prod access check --server <address>'."
        private const val NO_PROCEDURES = "none"

        fun of(answer: String): ServerSetup? {
            val values = ServerProtocol.valuesOf(answer)
            return ServerSetup(
                operator = values["operator"] ?: return null,
                level = values["level"] ?: return null,
                release = values["release"] ?: return null,
                program = values["digest"] ?: return null,
                procedures = values["procedures"] ?: NO_PROCEDURES,
            )
        }
    }
}
