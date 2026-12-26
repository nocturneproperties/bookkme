package com.bookk.user.domain.impl.operation

import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.domain.entity.throwIfAnyFailed
import com.bookk.server.user.client.api.event.UserEvent
import com.bookk.user.domain.api.entity.LegalDocumentNotice
import com.bookk.user.domain.api.operation.AnnounceLegalDocuments
import com.bookk.user.domain.datasource.LegalDocumentDataSource

internal class AnnounceLegalDocumentsImpl(
    private val legalDocumentDataSource: LegalDocumentDataSource,
    private val eventProducer: StandardEventProducer,
    private val transactionManager: TransactionManager,
) : AnnounceLegalDocuments {
    override suspend fun invoke(): Result<Unit> = runSuspendCatching {
        val notices = transactionManager.transactionOrThrow {
            legalDocumentDataSource.getNotices(NOTICES_PER_RUN)
        }

        notices.map { announce(it) }.throwIfAnyFailed()
    }

    private suspend fun announce(notice: LegalDocumentNotice): Result<Unit> = transactionManager.transaction {
        if (!legalDocumentDataSource.clearNotice(notice)) return@transaction

        eventProducer.send(announcementOf(notice))
    }

    private fun announcementOf(notice: LegalDocumentNotice): UserEvent.LegalDocumentAnnounced {
        return UserEvent.LegalDocumentAnnounced(
            userId = notice.userId,
            document = notice.version.document,
            version = notice.version.version,
            url = notice.version.url,
            effectiveAt = notice.version.effectiveAt,
            changes = notice.changes,
        )
    }

    private companion object {
        const val NOTICES_PER_RUN = 12
    }
}
