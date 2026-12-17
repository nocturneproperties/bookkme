package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.operation.DeletePastScheduleDays
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager

internal class DeletePastScheduleDaysImpl(
    private val businessDataSource: BusinessDataSource,
    private val employeeDataSource: EmployeeDataSource,
    private val transactionManager: TransactionManager,
) : DeletePastScheduleDays {
    override suspend fun invoke(): Result<Unit> = transactionManager.transaction {
        businessDataSource.deletePastScheduleDays()
        employeeDataSource.deletePastScheduleDays()
    }
}
