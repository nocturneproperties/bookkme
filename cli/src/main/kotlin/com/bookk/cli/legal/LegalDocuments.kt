package com.bookk.cli.legal

import com.bookk.cli.CommandRefused
import com.bookk.cli.access.OperationsServer

internal class LegalDocuments(private val server: OperationsServer) {

    fun requireReady(changes: Boolean) {
        if (changes) server.requireChangesAllowed()
        server.requireReady()
    }

    fun check(version: LegalVersion): LegalVersionState {
        return LegalVersionState.of(server.send("legal-check", version.fields()))
    }

    fun publish(version: LegalVersion, request: Int) {
        val published = mapOf("url" to version.addressIn(PageLanguage.ENGLISH))
        val answer = server.send("legal-publish", version.fields() + published + ("request" to "$request"))

        val expected = published + ("effective" to "${version.effectiveAt.epochSecond}")
        if (answer != expected) {
            throw CommandRefused("The server says that something else is published. Look at the version with --check.")
        }
    }

    fun checkAnnouncement(document: LegalDocument, version: String): LegalAnnouncement {
        return LegalAnnouncement.of(server.send("legal-announcement", fieldsOf(document, version)))
    }

    fun announce(
        document: LegalDocument,
        version: String,
        request: Int,
        expected: Int,
        changes: LegalChanges,
    ): Int {
        val change = mapOf("request" to "$request", "expected" to "$expected")
        val answer = server.send("legal-announce", fieldsOf(document, version) + changes.fields() + change)
        return answer["marked"]?.toIntOrNull()
            ?: throw CommandRefused("The server's answer has no number of accounts. Look at it with --check.")
    }

    private fun fieldsOf(document: LegalDocument, version: String): Map<String, String> {
        return mapOf("document" to document.name, "version" to version)
    }
}
