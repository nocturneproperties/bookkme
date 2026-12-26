package com.bookk.user.domain.api.entity

import kotlin.uuid.Uuid

data class LegalDocumentNotice(
    val userId: Uuid,
    val version: LegalDocumentVersion,
    val changes: LegalDocumentChanges,
) {

    companion object {
        fun stub(
            userId: Uuid = Uuid.random(),
            version: LegalDocumentVersion = LegalDocumentVersion.stub(),
            changes: LegalDocumentChanges = LegalDocumentChanges.stub(),
        ): LegalDocumentNotice {
            return LegalDocumentNotice(userId, version, changes)
        }
    }
}
