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
    val publish = PublishLegalVersion(environment, documents, pages, OperatorQuestions(console), console)
}
