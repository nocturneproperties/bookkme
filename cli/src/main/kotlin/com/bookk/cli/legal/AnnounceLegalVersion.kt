package com.bookk.cli.legal

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.legal.NoticeReach.Companion.accountsText
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class AnnounceLegalVersion(
    private val environment: Environment,
    private val documents: LegalDocuments,
    private val questions: OperatorQuestions,
    private val console: Console,
) {

    operator fun invoke(document: LegalDocument, version: String, request: Int?, onlyCheck: Boolean) {
        documents.requireReady(changes = !onlyCheck)

        val announcement = documents.checkAnnouncement(document, version)
        console.show(announcement.describe("${document.title} $version"))
        if (announcement.isAnnounced) console.show(announcement.describeProgress())
        if (announcement.isAnnounced && onlyCheck) return
        announcement.requireAnnounceable()

        showPlan(announcement)
        if (announcement.accounts == 0 || onlyCheck) return
        val number = questions.requestNumber(request)
        val changes = askChanges()
        if (!isApproved(version, announcement)) throw CommandRefused("Not confirmed. Nothing was changed.")
        announce(document, version, announcement, number, changes)
    }

    fun offer(document: LegalDocument, version: String, number: Int) {
        console.show("  Next       announce it now, or later with: ${commandFor(document, version)}\n")

        val announcement = documents.checkAnnouncement(document, version)
        announcement.requireAnnounceable()

        showPlan(announcement)
        if (announcement.accounts == 0) return
        val changes = askChanges()
        if (!isApproved(version, announcement)) return console.show("  Not announced. The version stays published.")
        announce(document, version, announcement, number, changes)
    }

    private fun showPlan(announcement: LegalAnnouncement) {
        val accounts = accountsText(announcement.accounts)
        val plan = "mark $accounts on ${environment.title} for the notice, which can't be undone\n"
        console.show(announcement.describePlan())
        console.show("  Will do    ${if (announcement.accounts == 0) "nothing" else plan}")
    }

    private fun askChanges(): LegalChanges {
        val changes = LegalChanges.askedFrom(console)
        console.show(changes.describe())
        return changes
    }

    private fun isApproved(version: String, announcement: LegalAnnouncement): Boolean {
        if (announcement.isShortNotice) {
            val prompt = "Type the version to announce it now on ${environment.title} with less notice: "
            return console.confirmTyped(prompt, expected = version)
        }
        return console.confirm("Announce it now to ${accountsText(announcement.accounts)} on ${environment.title}?")
    }

    private fun announce(
        document: LegalDocument,
        version: String,
        announcement: LegalAnnouncement,
        number: Int,
        changes: LegalChanges,
    ) {
        val marked = documents.announce(document, version, number, expected = announcement.accounts, changes)
        if (marked != announcement.accounts) {
            throw CommandRefused("The server says that ${accountsText(marked)} are marked. Look at it with --check.")
        }
        console.show("✓ ${accountsText(marked)} will get the notice · recorded under request $number")
        console.show("  See how many are still marked with: ${commandFor(document, version)} --check")
    }

    private fun commandFor(document: LegalDocument, version: String): String {
        return "bookkme ${environment.word} legal announce ${document.word} $version"
    }
}
