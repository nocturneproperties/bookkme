package com.bookk.cli.access

import com.bookk.cli.CommandRefused
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.release.InstallScript
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.security.MessageDigest
import kotlin.io.path.readBytes

internal class OperationsLogin(
    private val build: CliBuild,
    private val deployment: EmbeddedDeployment,
    private val operatorFolder: OperatorFolder,
    private val programs: Programs,
    private val place: Place,
    private val console: Console,
) : ServerAccess, OperationsServer {

    override fun check(server: String?) {
        val address = server ?: rememberedServer()
        if (!ADDRESS.matches(address)) throw CommandRefused("'$address' isn't the address of a server.")

        val answer = ask(address)
        if (answer.hasDatabase) operatorFolder.saveServer(address)
        requireSameProgram(answer)
        console.show("The server knows you as ${answer.operator}, with the ${answer.level} level.")
        if (!answer.hasDatabase) console.show(NO_DATABASE)
    }

    override fun requireReady() {
        val answer = ask(rememberedServer())
        requireSameProgram(answer)
        if (!answer.hasDatabase) throw CommandRefused(NO_DATABASE)
    }

    override fun requireChangesAllowed() {
        build.requireRelease()
    }

    override fun send(request: String, fields: Map<String, String>): Map<String, String> {
        val address = rememberedServer()
        val text = programs.send(SSH + listOf(address, request), ServerAnswer.inputOf(fields), place)
            ?: throw CommandRefused("The server $address gave no answer. Check what changed before trying again.")
        return ServerAnswer.read(text)
    }

    private fun rememberedServer(): String {
        return operatorFolder.readServer() ?: throw CommandRefused(UNKNOWN_SERVER)
    }

    private fun ask(address: String): Answer {
        val text = programs.read(SSH + listOf(address, "access"), place)
            ?: throw CommandRefused(
                "The server $address can't be reached or doesn't accept your SSH key. Someone with the " +
                    "infrastructure level can check whether your key is on the list.",
            )
        return Answer.of(text) ?: throw CommandRefused("The server $address didn't answer as a BookkMe server.")
    }

    private fun requireSameProgram(answer: Answer) {
        if (answer.runsProgram(digestOf(SERVER_PROGRAM), digestOf(PROCEDURES))) return

        if (answer.release == NO_RELEASE) {
            throw CommandRefused(
                "The server wasn't set up by a released bookkme, so either side can be older. Nothing was " +
                    "changed. Update bookkme first:\n\n  ${InstallScript.NEWEST}\n\nIf you have the newest one, " +
                    "someone with the infrastructure level has to run 'bookkme prod infra apply --tags ssh'.",
            )
        }
        if (build.isOlderThan(answer.release)) {
            throw CommandRefused(
                "The server was set up by bookkme ${answer.release}, and this is ${build.version}. Nothing was " +
                    "changed. Update bookkme with:\n\n  ${InstallScript.commandFor(answer.release)}",
            )
        }
        throw CommandRefused(
            "The server was set up by another bookkme than this one, ${build.version}. Nothing was changed. " +
                "Someone with the infrastructure level has to run 'bookkme prod infra apply --tags ssh' with " +
                "bookkme ${build.version}.",
        )
    }

    private fun digestOf(file: String): String {
        val content = deployment.unpacked { it.resolve(file).readBytes() }
        return MessageDigest.getInstance("SHA-256").digest(content).toHexString()
    }

    private class Answer(
        val operator: String,
        val level: String,
        val release: String,
        private val program: String,
        private val procedures: String,
    ) {
        val hasDatabase: Boolean = procedures != NO_PROCEDURES

        fun runsProgram(program: String, procedures: String): Boolean {
            return this.program == program && (!hasDatabase || this.procedures == procedures)
        }

        companion object {
            private const val NO_PROCEDURES = "none"

            fun of(text: String): Answer? {
                val values = ServerAnswer.valuesOf(text)
                return Answer(
                    operator = values["operator"] ?: return null,
                    level = values["level"] ?: return null,
                    release = values["release"] ?: return null,
                    program = values["digest"] ?: return null,
                    procedures = values["procedures"] ?: NO_PROCEDURES,
                )
            }
        }
    }

    private companion object {
        const val NO_RELEASE = "0.0.0"
        const val SERVER_PROGRAM = "ansible/roles/ssh_access/files/bookkme-operations.py"
        const val PROCEDURES = "ansible/roles/ssh_access/files/operations.sql"
        const val NO_DATABASE = "This server doesn't have the database that account commands need, so it isn't " +
            "remembered. Name the one that has it: 'bookkme prod access check --server <address>'."
        const val UNKNOWN_SERVER = "bookkme doesn't know the server yet. Name it once, and it is remembered: " +
            "'bookkme prod access check --server <address>'."
        val ADDRESS = Regex("""[A-Za-z0-9][A-Za-z0-9.:-]*""")
        val SSH = listOf("ssh", "-T", "-o", "ClearAllForwardings=yes", "-o", "ConnectTimeout=15", "-l", "operations")
    }
}
