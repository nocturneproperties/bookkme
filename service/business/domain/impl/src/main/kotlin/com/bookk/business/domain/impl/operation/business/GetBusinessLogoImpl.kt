package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.business.domain.api.business.operation.GetBusinessLogo
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlin.uuid.Uuid

internal class GetBusinessLogoImpl(
    private val businessDataSource: BusinessDataSource,
    private val transactionManager: TransactionManager,
) : GetBusinessLogo {
    override suspend fun invoke(businessId: Uuid): Result<LogoImage> = transactionManager.transaction {
        businessDataSource.getLogo(businessId) ?: throw GetBusinessLogo.Error.NotFound()
    }
}
