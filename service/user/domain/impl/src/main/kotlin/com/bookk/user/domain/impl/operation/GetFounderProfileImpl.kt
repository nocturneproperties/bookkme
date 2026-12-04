package com.bookk.user.domain.impl.operation

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.user.domain.api.entity.FounderProfile
import com.bookk.user.domain.api.operation.GetFounderProfile
import com.bookk.user.domain.datasource.LegalDocumentDataSource
import com.bookk.user.domain.datasource.UserDataSource
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class GetFounderProfileImpl(
    private val userDataSource: UserDataSource,
    private val legalDocumentDataSource: LegalDocumentDataSource,
    private val transactionManager: TransactionManager,
) : GetFounderProfile {

    override suspend fun invoke(userId: Uuid): Result<FounderProfile> = transactionManager.transaction {
        val user = userDataSource.getUserById(userId) ?: throw GetFounderProfile.Error.UserNotFound()
        val acceptances = legalDocumentDataSource.getAcceptances(userId)
        val versionsInEffect = legalDocumentDataSource.getVersionsInEffect(Clock.System.now())
        FounderProfile(user, legalDocumentsAccepted = versionsInEffect.all { it.isAcceptedIn(acceptances) })
    }
}
