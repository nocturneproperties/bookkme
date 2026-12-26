package com.bookk.cli.legal

import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class PublishLegalVersion(
    private val environment: Environment,
    private val documents: LegalDocuments,
    private val pages: LegalPages,
    private val announceLegalVersion: AnnounceLegalVersion,
    private val questions: OperatorQuestions,
    private val console: Console,
) {

    operator fun invoke(version: LegalVersion, request: Int?, onlyCheck: Boolean) {
        documents.requireReady(changes = !onlyCheck)
        val number = if (onlyCheck) null else questions.requestNumber(request)

        val state = documents.check(version)
        console.show(state.describe(version))
        state.requirePublishable()
        pages.requireLive(version)
        console.show(describePlan(version, state))
        if (number == null) return
        publish(version, number)
        if (!state.appliesAtOnce) announceLegalVersion.offer(version.document, version.name, number)
    }

    private fun describePlan(version: LegalVersion, state: LegalVersionState): String {
        val languages = PageLanguage.entries.joinToString(", ") { it.title }
        val warning = "  Warning    That is now or in the past, so the version is required at once for " +
            "${version.document.requiredFor}\n"
        return "  Page       ${version.addressIn(PageLanguage.ENGLISH)} · live in $languages\n" +
            "  Will do    publish it on ${environment.title}, in effect from ${version.effectiveTime}\n" +
            if (state.appliesAtOnce) warning else "  Then       ask whether to announce it now\n"
    }

    private fun publish(version: LegalVersion, number: Int) {
        console.requireConfirmation("Publish it on ${environment.title}? It can't be changed or deleted afterwards.")
        documents.publish(version, number)
        console.show("✓ ${version.document.title} ${version.name} is published · recorded under request $number")
    }
}
