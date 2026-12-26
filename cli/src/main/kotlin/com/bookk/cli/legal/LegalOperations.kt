package com.bookk.cli.legal

import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class LegalOperations(
    environment: Environment,
    documents: LegalDocuments,
    pages: LegalPages,
    console: Console,
) {
    private val questions = OperatorQuestions(console)
    val announce = AnnounceLegalVersion(environment, documents, questions, console)
    val publish = PublishLegalVersion(environment, documents, pages, announce, questions, console)
}
